package org.checkerframework.checker.index.upperbound;

import com.sun.source.tree.Tree;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.value.ValueAnnotatedTypeFactory;
import org.checkerframework.common.value.ValueCheckerUtils;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.BinaryOperation;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.framework.util.dependenttypes.DependentTypesError;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.TreeUtils;

/**
 * An offset equation is 2 sets of Java expression strings, one set of added terms and one set of
 * subtracted terms, and a single integer constant. The Java expression strings have been
 * standardized and viewpoint-adapted.
 *
 * <p>For example, the offset equation for {@code "end - start - 1"} has {@code "end"} as its only
 * added term, {@code "start"} as its only subtracted term, and -1 as its integer constant. Integer
 * literals are folded into the integer constant rather than being kept as terms, so an offset
 * equation with no added terms and no subtracted terms is just an integer constant, as {@link
 * #ZERO} is.
 *
 * <p>An offset equation represents the {@code offset} element of an Index Checker annotation such
 * as {@code @LTLengthOf}. For example, {@code @LTLengthOf(value = "a", offset = "end - start - 1")}
 * means that the annotated expression plus {@code end - start - 1} is less than {@code a.length}.
 * The Upper Bound Checker adds, subtracts, and compares offset equations in order to compute types;
 * for instance, if {@code i} has that type, then {@code i + 1} has type {@code @LTLengthOf(value =
 * "a", offset = "end - start - 2")}.
 *
 * <p>An OffsetEquation is mutable.
 */
public class OffsetEquation {
  /** The equation for 0 (zero). */
  public static final OffsetEquation ZERO = createOffsetForInt(0);

  /** The equation for -1. */
  public static final OffsetEquation NEG_1 = createOffsetForInt(-1);

  /** The equation for 1. */
  public static final OffsetEquation ONE = createOffsetForInt(1);

  /**
   * Mutable list of terms that have been added to this. It is always sorted, so that two equations
   * that differ only in the order in which their terms were added are equal.
   */
  private final List<String> addedTerms;

  /**
   * Mutable list of terms that have been subtracted from this. It is always sorted, so that two
   * equations that differ only in the order in which their terms were subtracted are equal.
   */
  private final List<String> subtractedTerms;

  /**
   * The integer offset. It is within the range of {@code int}, except possibly while this equation
   * is being created from an expression. See {@link #checkIntRange}.
   */
  private long intValue;

  /** Non-null if an error has occurred. */
  private @Nullable String error;

  /** Create a new OffsetEquation. */
  private OffsetEquation() {
    addedTerms = new ArrayList<>(1);
    subtractedTerms = new ArrayList<>(1);
    this.intValue = 0;
    this.error = null;
  }

  /**
   * Create a new OffsetEquation that is a copy of the given one.
   *
   * @param other the OffsetEquation to copy
   */
  protected OffsetEquation(OffsetEquation other) {
    this.addedTerms = new ArrayList<>(other.addedTerms);
    this.subtractedTerms = new ArrayList<>(other.subtractedTerms);
    this.intValue = other.intValue;
    this.error = other.error;
  }

  public boolean hasError() {
    return error != null;
  }

  public @Nullable String getError() {
    return error;
  }

  @Override
  public boolean equals(@Nullable Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }

    OffsetEquation that = (OffsetEquation) o;

    return intValue == that.intValue
        && addedTerms.equals(that.addedTerms)
        && subtractedTerms.equals(that.subtractedTerms)
        && Objects.equals(error, that.error);
  }

  @Override
  public int hashCode() {
    return Objects.hash(addedTerms, subtractedTerms, intValue, error);
  }

  @Override
  public String toString() {
    if (addedTerms.isEmpty() && subtractedTerms.isEmpty()) {
      return String.valueOf(intValue);
    }
    String adds = String.join(" + ", addedTerms);
    String minus = String.join(" - ", subtractedTerms);
    if (subtractedTerms.size() == 1 && addedTerms.isEmpty()) {
      minus = "-" + minus;
    } else if (!subtractedTerms.isEmpty()) {
      minus = " - " + minus;
    }
    String terms = (adds + minus).trim();
    if (intValue != 0) {
      if (terms.isEmpty()) {
        terms += intValue;
      } else if (intValue == Integer.MIN_VALUE) {
        // Do not use binary "-", because 2147483648 is not a legal int literal.
        terms += " + " + intValue;
      } else {
        char op = intValue > 0 ? '+' : '-';
        terms += " " + op + " " + Math.abs(intValue);
      }
    }
    return terms;
  }

  /**
   * Makes a copy of this offset and removes any added terms that are accesses to the length of the
   * listed sequences. If any terms were removed, then the copy is returned. Otherwise, null is
   * returned.
   *
   * @param sequences list of sequences (arrays or strings)
   * @return a copy of this equation with array.length and string.length() removed or null if no
   *     array.lengths or string.length() could be removed
   */
  public @Nullable OffsetEquation removeSequenceLengths(List<String> sequences) {
    OffsetEquation copy = new OffsetEquation(this);
    boolean simplified = false;
    for (String sequence : sequences) {
      String arrayLen = sequence + ".length";
      if (addedTerms.contains(arrayLen)) {
        copy.addedTerms.remove(arrayLen);
        simplified = true;
      }
      String stringLen = sequence + ".length()";
      if (addedTerms.contains(stringLen)) {
        copy.addedTerms.remove(stringLen);
        simplified = true;
      }
    }
    return simplified ? copy : null;
  }

  /**
   * Adds or subtracts the other equation to a copy of this one.
   *
   * <p>If subtraction is specified, then every term in other is subtracted.
   *
   * @param op '-' for subtraction or '+' for addition
   * @param other equation to add or subtract
   * @return a copy of this equation +/- other
   */
  public OffsetEquation copyAdd(char op, OffsetEquation other) {
    assert op == '-' || op == '+';
    OffsetEquation copy = new OffsetEquation(this);
    if (op == '+') {
      copy.plus(other);
    } else {
      copy.minus(other);
    }
    return copy;
  }

  /**
   * Adds the given equation to this equation, side-effecting this equation.
   *
   * @param eq the equation to add to this equation
   */
  private void plus(OffsetEquation eq) {
    addInt(eq.getIntPart());
    for (String term : eq.addedTerms) {
      addTerm('+', term);
    }
    for (String term : eq.subtractedTerms) {
      addTerm('-', term);
    }
  }

  /**
   * Subtracts the given equation from this equation, side-effecting this equation.
   *
   * @param eq the equation to subtract from this equation
   */
  private void minus(OffsetEquation eq) {
    addInt(-1 * eq.getIntPart());
    for (String term : eq.addedTerms) {
      addTerm('-', term);
    }
    for (String term : eq.subtractedTerms) {
      addTerm('+', term);
    }
  }

  /**
   * Returns true if this equation is known to be less than or equal to the other equation.
   *
   * @param other equation
   * @return true if this equation is known to be less than or equal to the other equation
   */
  public boolean lessThanOrEqual(OffsetEquation other) {
    return (isOnlyInt() && other.isOnlyInt() && getIntPart() <= other.getIntPart())
        || this.equals(other);
  }

  /**
   * Returns true if this equation is a single int value.
   *
   * @return true if this equation is a single int value
   */
  public boolean isOnlyInt() {
    return addedTerms.isEmpty() && subtractedTerms.isEmpty();
  }

  /**
   * Returns the int part of this equation.
   *
   * <p>The equation might or might not have other terms. Use {@link #isOnlyInt()} to determine if
   * the equation is only this int value.
   *
   * @return the int part of this equation
   */
  public int getIntPart() {
    return (int) intValue;
  }

  /**
   * Returns true if this equation is exactly -1.
   *
   * @return true if this equation is exactly -1
   */
  public boolean isNegOne() {
    return isOnlyInt() && getIntPart() == -1;
  }

  /**
   * Returns true if this equation is only an int value that is non-negative.
   *
   * @return true if this equation is only an int value that is non-negative
   */
  public boolean isNonNegativeInt() {
    return isOnlyInt() && getIntPart() >= 0;
  }

  /**
   * Returns true if this equation is only an int value that is non-positive.
   *
   * @return true if this equation is only an int value that is non-positive
   */
  public boolean isNonPositiveInt() {
    return isOnlyInt() && getIntPart() <= 0;
  }

  /**
   * Adds {@code expression} to this equation or subtracts it from this equation, side-effecting
   * this equation. If {@code expression} is a sum or difference, then this method adds or subtracts
   * each of its terms separately; see {@link #createOffsetFromJavaExpression}.
   *
   * <p>This method does not check the range of the resulting int value. After adding all the
   * expressions, a client must call {@link #checkIntRange}.
   *
   * @param operator '+' to add {@code expression}, or '-' to subtract it
   * @param expression a Java expression
   */
  private void addExpression(char operator, String expression) {
    String code = DependentTypesHelper.withoutLiteralContents(expression);
    if (hasLooselyBindingOperator(code)) {
      // The parentheses preserve the meaning when `toString()` combines the term with other terms.
      addNormalizedTerm(operator, "(" + expression.trim() + ")");
      return;
    }

    int index = 0;
    while (index < code.length()) {
      char termOperator = operator;
      if (index > 0) {
        // `index` is the index of a binary + or -.
        if (code.charAt(index) == '-') {
          termOperator = negate(operator);
        }
        index++;
      }
      int endIndex = endOfTerm(code, index);
      addTerm(termOperator, expression.substring(index, endIndex));
      index = endIndex;
    }
  }

  /**
   * Adds {@code term} to this equation or subtracts it from this equation, depending on {@code
   * operator}:
   *
   * <ul>
   *   <li>If {@code term} is an integer literal, this method changes the int value of this
   *       equation. If the value of the literal (with the operator applied) is outside the range of
   *       {@code int}, then this equation gets an error.
   *   <li>If {@code term} starts or ends with {@code ++} or {@code --}, then this equation gets an
   *       error. For example, {@code "--y"} is a decrement, which is different from {@code "- -y"}.
   *   <li>If {@code term} starts with a sign, this method combines the sign with {@code operator}.
   *       For example, adding {@code "-y"} is the same as subtracting {@code "y"}. This makes an
   *       equation equal to the result of parsing its string representation, in which any added
   *       term might come first.
   *   <li>If {@code term} is a parenthesized expression, this method adds or subtracts each term of
   *       the expression.
   *   <li>Otherwise, this method places {@code term} in the added or subtracted terms set.
   * </ul>
   *
   * <p>This method does not check the range of the resulting int value. After adding all the terms,
   * a client that might have added integer literals must call {@link #checkIntRange}.
   *
   * @param operator '+' or '-'
   * @param term an int value or Java expression to add to this equation. Its outermost operator, if
   *     any, binds more tightly than binary + and -.
   */
  private void addTerm(char operator, String term) {
    term = term.trim();
    if (isIntLiteral(term)) {
      long value;
      try {
        value = Long.parseLong(term);
      } catch (NumberFormatException e) {
        // The literal is outside the range of long, so it is outside the range of int.
        error = term;
        return;
      }
      // Apply the operator before checking the range:  2147483648 is not an int but its negation
      // is, and -2147483648 is an int but its negation is not.
      if (operator == '-') {
        value = -value;
      }
      if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
        error = term;
        return;
      }
      intValue += value;
      return;
    }
    if (term.startsWith("++")
        || term.startsWith("--")
        || term.endsWith("++")
        || term.endsWith("--")) {
      error = term;
      return;
    }
    if (term.startsWith("-")) {
      addTerm(negate(operator), term.substring(1));
      return;
    }
    if (term.startsWith("+")) {
      addTerm(operator, term.substring(1));
      return;
    }
    if (isParenthesized(term)) {
      addExpression(operator, term.substring(1, term.length() - 1));
      return;
    }
    addNormalizedTerm(operator, term);
  }

  /**
   * Places {@code term} in the added or subtracted terms set, depending on operator, or cancels it
   * with an equal term in the other set.
   *
   * @param operator '+' or '-'
   * @param term a Java expression that is not an integer literal, does not start with a sign, and
   *     is parenthesized only if its outermost operator binds less tightly than binary + and -
   */
  private void addNormalizedTerm(char operator, String term) {
    if (operator == '-') {
      if (addedTerms.contains(term)) {
        addedTerms.remove(term);
      } else {
        insertSorted(subtractedTerms, term);
      }
    } else if (operator == '+') {
      if (subtractedTerms.contains(term)) {
        subtractedTerms.remove(term);
      } else {
        insertSorted(addedTerms, term);
      }
    } else {
      assert false;
    }
  }

  /**
   * If the int value of this equation is outside the range of {@code int}, gives this equation an
   * error. Wrapping around instead would make this equation equal to one that represents a
   * different value.
   *
   * <p>Call this only after adding all the terms, because a partial sum may be outside the range of
   * {@code int}. For example, {@code n + 2147483647 + 1 - 1} is representable.
   */
  private void checkIntRange() {
    if (intValue < Integer.MIN_VALUE || intValue > Integer.MAX_VALUE) {
      if (error == null) {
        error = String.valueOf(intValue);
      }
      intValue = 0;
    }
  }

  /**
   * Inserts {@code term} into {@code terms}, keeping {@code terms} sorted. If {@code terms} already
   * contains {@code term}, then {@code terms} will contain another occurrence of {@code term}.
   *
   * @param terms a sorted list of terms; this method side-effects it
   * @param term the term to insert
   */
  private static void insertSorted(List<String> terms, String term) {
    int index = Collections.binarySearch(terms, term);
    terms.add(index >= 0 ? index : -index - 1, term);
  }

  /**
   * Adds the given value to the int part of this equation, side-effecting this equation. The sum
   * wraps around if it overflows.
   *
   * @param value the value to add to the int part of this equation
   */
  private void addInt(int value) {
    intValue = (int) (intValue + value);
  }

  /**
   * Returns the opposite of {@code operator}.
   *
   * @param operator '+' or '-'
   * @return '-' if {@code operator} is '+', or '+' if {@code operator} is '-'
   */
  private static char negate(char operator) {
    return operator == '+' ? '-' : '+';
  }

  /**
   * Returns an offset equation in the given set that is only an int value, or null if there isn't
   * one.
   *
   * @param equationSet a set of offset equations
   * @return an offset equation that is only an int value, or null if there isn't one
   */
  public static @Nullable OffsetEquation getOnlyIntOffsetEquation(Set<OffsetEquation> equationSet) {
    for (OffsetEquation eq : equationSet) {
      if (eq.isOnlyInt()) {
        return eq;
      }
    }
    return null;
  }

  /**
   * Creates an offset equation that is only the int value specified.
   *
   * @param value int value of the equation
   * @return an offset equation that is only the int value specified
   */
  public static OffsetEquation createOffsetForInt(int value) {
    OffsetEquation equation = new OffsetEquation();
    equation.intValue = value;
    return equation;
  }

  /**
   * Creates an offset equation from the expressionEquation. The expressionEquation can be several
   * Java expressions added or subtracted from each other. The expressionEquation can also start
   * with + or -. If the expressionEquation is the empty string, then the offset equation returned
   * is zero.
   *
   * <p>A + or - that is within parentheses, brackets, braces, or a literal is part of a term. For
   * example, the terms of {@code "z * (b + 1) - y"} are {@code "z * (b + 1)"} and {@code "y"}.
   * Likewise, a unary + or - is part of a term, as in {@code "x * -y"}.
   *
   * <p>As an exception, if an entire term is a parenthesized sum, then this method distributes the
   * operator before the term over the sum. For example, the equation for {@code "s.length() - (b +
   * 1)"} has {@code "s.length()"} as its only added term, {@code "b"} as its only subtracted term,
   * and -1 as its integer constant. Similarly, if a term starts with a sign, then this method
   * combines the sign with the operator before the term: the equation for {@code "x + -y"} is that
   * for {@code "x - y"}, and the equation for {@code "x - -y"} is that for {@code "x + y"}.
   *
   * <p>If the outermost operator of an expression binds less tightly than + and -, then the whole
   * expression is a single term. For example, {@code "n & m - 1"} means {@code "n & (m - 1)"}, so
   * its only term is {@code "(n & m - 1)"}.
   *
   * @param expressionEquation a Java expression made up of sums and differences
   * @return an offset equation created from expressionEquation. It has an error if an integer
   *     literal, or the sum of all the integer literals, is outside the range of {@code int}, or if
   *     a term starts or ends with an increment or decrement operator.
   */
  public static OffsetEquation createOffsetFromJavaExpression(String expressionEquation) {
    expressionEquation = expressionEquation.trim();
    OffsetEquation equation = new OffsetEquation();
    if (DependentTypesError.isExpressionError(expressionEquation)) {
      equation.error = expressionEquation;
      return equation;
    }

    equation.addExpression('+', expressionEquation);
    equation.checkIntRange();
    return equation;
  }

  /** A regular expression that matches an integer literal. */
  private static Pattern intPattern = Pattern.compile("[-+]?[0-9]+");

  /**
   * Returns true if the given string is an integer literal.
   *
   * @param string a string
   * @return true if the given string is an integer literal
   */
  private static boolean isIntLiteral(String string) {
    return intPattern.matcher(string).matches();
  }

  /**
   * Returns the index of the end of the term that starts at {@code start}: the index of the first
   * binary + or - that is not within parentheses, brackets, or braces, or the length of {@code
   * code} if there is no such operator.
   *
   * @param code a Java expression, without the contents of its literals (see {@link
   *     DependentTypesHelper#withoutLiteralContents})
   * @param start the index in {@code code} at which a term starts
   * @return the index in {@code code} just after the end of the term
   */
  private static int endOfTerm(String code, int start) {
    // The number of unclosed parentheses, brackets, and braces.
    int depth = 0;
    // True if the most recent non-whitespace character ends an operand.  If so, a + or - that
    // follows it is a binary operator rather than a unary operator.
    boolean afterOperand = false;
    int c;
    for (int i = start; i < code.length(); i += Character.charCount(c)) {
      c = code.codePointAt(i);
      if (Character.isWhitespace(c)) {
        continue;
      }
      switch (c) {
        case '(', '[', '{' -> depth++;
        case ')', ']', '}' -> depth--;
        case '+', '-' -> {
          if (depth == 0 && afterOperand) {
            if (i + 1 < code.length() && code.charAt(i + 1) == c) {
              // A postfix ++ or -- is part of the term.  `afterOperand` remains true.
              i++;
              continue;
            }
            return i;
          }
        }
        default -> {}
      }
      afterOperand = Character.isJavaIdentifierPart(c) || ")]}\"'".indexOf(c) != -1;
    }
    return code.length();
  }

  /**
   * Returns true if {@code code} contains an operator that binds less tightly than binary + and -
   * and that is not within parentheses, brackets, or braces. Examples are {@code <<}, {@code <},
   * {@code ==}, {@code &}, and {@code ?:}.
   *
   * @param code a Java expression, without the contents of its literals (see {@link
   *     DependentTypesHelper#withoutLiteralContents})
   * @return true if the outermost operator of {@code code} binds less tightly than + and -
   */
  private static boolean hasLooselyBindingOperator(String code) {
    int depth = 0;
    for (int i = 0; i < code.length(); i++) {
      char c = code.charAt(i);
      switch (c) {
        case '(', '[', '{' -> depth++;
        case ')', ']', '}' -> depth--;
        case '<', '>', '=', '&', '^', '|', '?' -> {
          if (depth == 0) {
            return true;
          }
        }
        default -> {}
      }
    }
    return false;
  }

  /**
   * Returns true if a single pair of parentheses encloses all of {@code term}. For example, returns
   * true for {@code "(a + b)"} and false for {@code "(a + b) * (c + d)"}.
   *
   * @param term a Java expression, without leading or trailing whitespace
   * @return true if a single pair of parentheses encloses all of {@code term}
   */
  private static boolean isParenthesized(String term) {
    if (!term.startsWith("(")) {
      return false;
    }
    String code = DependentTypesHelper.withoutLiteralContents(term);
    int depth = 0;
    for (int i = 0; i < code.length(); i++) {
      char c = code.charAt(i);
      if (c == '(') {
        depth++;
      } else if (c == ')') {
        depth--;
        if (depth == 0) {
          return i == code.length() - 1;
        }
      }
    }
    return false;
  }

  /**
   * If node is an int value known at compile time, then the returned equation is just the int value
   * or, if op is '-', the returned equation is the negation of the int value.
   *
   * <p>Otherwise, null is returned. In particular, null is returned if the resulting value is at
   * most {@code Integer.MIN_VALUE} or greater than {@code Integer.MAX_VALUE}, as for the {@code
   * long} constant {@code 4294967296L}, which narrowing to an int would turn into 0.
   *
   * @param node the Node from which to create an offset equation
   * @param factory a ValueAnnotatedTypeFactory
   * @param op '+' or '-'
   * @return an offset equation from the known value, or null if the value isn't known
   */
  public static @Nullable OffsetEquation createOffsetFromNodesValue(
      Node node, ValueAnnotatedTypeFactory factory, char op) {
    assert op == '+' || op == '-';
    if (node.getTree() != null && TreeUtils.isExpressionTree(node.getTree())) {
      Long i = ValueCheckerUtils.getExactValue(node.getTree(), factory);
      if (i != null) {
        if (op == '-') {
          i = -i;
        }
        // Integer.MIN_VALUE is excluded, as elsewhere in the Upper Bound Checker, because it has no
        // int negation.
        if (i <= Integer.MIN_VALUE || i > Integer.MAX_VALUE) {
          return null;
        }
        OffsetEquation eq = new OffsetEquation();
        eq.addInt(i.intValue());
        return eq;
      }
    }
    return null;
  }

  /**
   * Creates an offset equation from the Node.
   *
   * <p>If node is nondeterministic, then the returned equation has an error. An equation cancels
   * equal terms, but two evaluations of a nondeterministic expression might yield different values.
   *
   * <p>Otherwise, the equation has a separate term for each operand of a sum or difference, at any
   * depth. For example, if node is {@code b - (c - 1)} and op is '-', then the returned equation is
   * {@code c - b - 1}. Each term is the string representation of a {@link JavaExpression}. If an
   * operand cannot be represented as a {@link JavaExpression}, then the returned equation has an
   * error.
   *
   * @param node the Node from which to create an offset equation
   * @param factory an AnnotationProvider
   * @param op '+' or '-'
   * @return an offset equation for node if op is '+', or for the negation of node if op is '-'
   */
  public static OffsetEquation createOffsetFromNode(
      Node node, AnnotationProvider factory, char op) {
    assert op == '+' || op == '-';
    if (!JavaExpression.fromNode(node).isDeterministic(factory)) {
      OffsetEquation errorEquation = new OffsetEquation();
      errorEquation.error = node.toString();
      return errorEquation;
    }
    OffsetEquation eq = new OffsetEquation();
    eq.addJavaExpression(op, JavaExpression.fromNode(node));
    eq.checkIntRange();
    return eq;
  }

  /**
   * Adds {@code expression} to this equation or subtracts it from this equation, side-effecting
   * this equation. If {@code expression} is a sum or difference, then adds or subtracts each of its
   * operands separately. If an operand is {@link Unknown}, then this equation gets an error.
   *
   * <p>This method does not check the range of the resulting int value. The caller must call {@link
   * #checkIntRange} afterward.
   *
   * @param op '+' to add {@code expression}, or '-' to subtract it
   * @param expression the expression to add or subtract
   */
  private void addJavaExpression(char op, JavaExpression expression) {
    if (expression instanceof Unknown) {
      error = expression.toString();
    } else if (expression instanceof BinaryOperation sum
        && sum.getOperationKind() == Tree.Kind.PLUS) {
      addJavaExpression(op, sum.getLeft());
      addJavaExpression(op, sum.getRight());
    } else if (expression instanceof BinaryOperation difference
        && difference.getOperationKind() == Tree.Kind.MINUS) {
      addJavaExpression(op, difference.getLeft());
      addJavaExpression(op == '+' ? '-' : '+', difference.getRight());
    } else {
      addExpression(op, expression.toString());
    }
  }
}
