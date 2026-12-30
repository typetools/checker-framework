package org.checkerframework.checker.index.upperbound;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.value.ValueAnnotatedTypeFactory;
import org.checkerframework.common.value.ValueCheckerUtils;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NumericalAdditionNode;
import org.checkerframework.dataflow.cfg.node.NumericalSubtractionNode;
import org.checkerframework.dataflow.expression.BinaryOperation;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.UnaryOperation;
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

  /** The integer offset. */
  private int intValue;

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
      // The space prevents "-" and a term such as "-y + z" from forming the token "--".
      minus = (minus.startsWith("-") ? "- " : "-") + minus;
    } else if (!subtractedTerms.isEmpty()) {
      minus = " - " + minus;
    }
    String terms = (adds + minus).trim();
    if (intValue != 0) {
      char op = intValue > 0 ? '+' : '-';
      if (terms.isEmpty()) {
        terms += intValue;
      } else {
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
   * Returns true if this equation is known to be less than or equal to the other equation, when
   * accesses of the lengths of sequences that have the same length are treated as equal. For
   * example, {@code a.length - 1} is less than or equal to {@code b.length} if {@code a} and {@code
   * b} have the same length. Only whole length accesses, such as {@code a.length} and {@code
   * a.length()}, are treated as equal; other terms must match exactly.
   *
   * @param other equation
   * @param haveSameLength returns true if its two arguments are sequences that have the same length
   * @return true if this equation is known to be less than or equal to the other equation
   */
  /*package-private*/ boolean lessThanOrEqualUpToSameLen(
      OffsetEquation other, BiPredicate<String, String> haveSameLength) {
    // An equation that has an error is comparable only to an equal equation.
    if (hasError() || other.hasError()) {
      return this.equals(other);
    }
    // Compare the int parts directly, because their difference might overflow.
    if (intValue > other.intValue) {
      return false;
    }
    // The terms of `difference` are those of other - this.  This is less than or equal to other if
    // the terms cancel, when equal lengths cancel.
    OffsetEquation difference = other.copyAdd('-', this);
    return termsMatch(difference.addedTerms, difference.subtractedTerms, haveSameLength);
  }

  /**
   * Returns true if the terms in the two lists can be paired such that the terms in each pair are
   * equal, according to {@link #termsAreEqual}. That relation is not transitive, so pairing each
   * term with the first unpaired term that is equal to it might fail even though a complete pairing
   * exists. Therefore, this method computes a bipartite matching.
   *
   * @param terms1 a list of terms
   * @param terms2 a list of terms
   * @param haveSameLength returns true if its two arguments, a sequence in {@code terms1} and a
   *     sequence in {@code terms2}, have the same length
   * @return true if the terms in the two lists can be paired such that each pair is equal
   */
  private static boolean termsMatch(
      List<String> terms1, List<String> terms2, BiPredicate<String, String> haveSameLength) {
    if (terms1.size() != terms2.size()) {
      return false;
    }
    // For each term in `terms2`, the index in `terms1` of its partner, or -1 if it has none.
    int[] partners = new int[terms2.size()];
    Arrays.fill(partners, -1);
    for (int i = 0; i < terms1.size(); i++) {
      boolean[] visited = new boolean[terms2.size()];
      if (!findPartner(i, terms1, terms2, haveSameLength, partners, visited)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Pairs the term at {@code index1} in {@code terms1} with a term in {@code terms2}, if possible.
   * Might change the partners of other terms in {@code terms1}, but each of them still has a
   * partner.
   *
   * @param index1 the index in {@code terms1} of a term that needs a partner
   * @param terms1 a list of terms
   * @param terms2 a list of terms
   * @param haveSameLength returns true if its two arguments, a sequence in {@code terms1} and a
   *     sequence in {@code terms2}, have the same length
   * @param partners for each term in {@code terms2}, the index in {@code terms1} of its partner, or
   *     -1 if it has none; is side-effected by this method
   * @param visited for each term in {@code terms2}, true if this search has already tried it; is
   *     side-effected by this method
   * @return true if the term at {@code index1} now has a partner
   */
  private static boolean findPartner(
      int index1,
      List<String> terms1,
      List<String> terms2,
      BiPredicate<String, String> haveSameLength,
      int[] partners,
      boolean[] visited) {
    for (int i = 0; i < terms2.size(); i++) {
      if (visited[i] || !termsAreEqual(terms1.get(index1), terms2.get(i), haveSameLength)) {
        continue;
      }
      visited[i] = true;
      if (partners[i] == -1
          || findPartner(partners[i], terms1, terms2, haveSameLength, partners, visited)) {
        partners[i] = index1;
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the two terms are the same expression, or if they are the lengths of two
   * sequences that have the same length. One sequence may be an array and the other a string, as in
   * {@code a.length} and {@code s.length()}.
   *
   * @param term1 a term
   * @param term2 a term
   * @param haveSameLength returns true if its two arguments, a sequence in {@code term1} and a
   *     sequence in {@code term2}, have the same length
   * @return true if the two terms are known to have the same value
   */
  private static boolean termsAreEqual(
      String term1, String term2, BiPredicate<String, String> haveSameLength) {
    if (term1.equals(term2)) {
      return true;
    }
    String receiver1 = lengthReceiver(term1);
    String receiver2 = lengthReceiver(term2);
    return receiver1 != null
        && receiver2 != null
        // If the terms differ but their receivers do not, then the terms are a field `length` and a
        // method `length()` of the same object, which is not a sequence.
        && !receiver1.equals(receiver2)
        && haveSameLength.test(receiver1, receiver2);
  }

  /**
   * Returns the receiver of a length access. For example, returns "a" for both "a.length" and
   * "a.length()".
   *
   * @param term a term
   * @return the receiver of the length access {@code term}, or null if {@code term} is not a length
   *     access
   */
  private static @Nullable String lengthReceiver(String term) {
    for (String suffix : new String[] {".length", ".length()"}) {
      if (term.endsWith(suffix)) {
        return term.substring(0, term.length() - suffix.length());
      }
    }
    return null;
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
    return intValue;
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
   * Adds the term to this equation. If {@code term} is an integer, then it is added or subtracted,
   * depending on operator, from the int value of this equation. Otherwise, the term is placed in
   * the added or subtracted terms set, depending on operator. If {@code term} is an integer literal
   * whose value (with the operator applied) is outside the range of {@code int}, then this equation
   * gets an error.
   *
   * @param operator '+' or '-'
   * @param term an int value or Java expression to add to this equation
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
      addInt((int) value);
      return;
    }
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
   * Adds the term to this equation, after combining any signs at the start of the term with the
   * operator. For example, adding {@code "-y"} is the same as subtracting {@code "y"}. This makes
   * an equation equal to the result of parsing its string representation, in which any added term
   * might come first.
   *
   * @param operator '+' or '-'
   * @param term an int value or Java expression to add to this equation. A sign at its start, if
   *     any, applies to all of it.
   */
  private void addSignedTerm(char operator, String term) {
    term = term.trim();
    // `addTerm` handles a signed integer literal, including the minimum int value.
    while (!isIntLiteral(term) && (term.startsWith("-") || term.startsWith("+"))) {
      if (term.startsWith("-")) {
        operator = operator == '+' ? '-' : '+';
      }
      term = term.substring(1).trim();
    }
    addTerm(operator, term);
  }

  /**
   * Adds the given value to the int part of this equation, side-effecting this equation.
   *
   * @param value the value to add to the int part of this equation
   */
  private void addInt(int value) {
    intValue += value;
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
   * example, the terms of {@code "s.length() - (b + 1)"} are {@code "s.length()"} and {@code "(b +
   * 1)"}. Likewise, a unary + or - is part of a term, as in {@code "x * -y"}. However, a sign at
   * the start of a term is combined with the operator before the term: the equation for {@code "x +
   * -y"} is that for {@code "x - y"}.
   *
   * @param expressionEquation a Java expression made up of sums and differences
   * @return an offset equation created from expressionEquation
   */
  public static OffsetEquation createOffsetFromJavaExpression(String expressionEquation) {
    expressionEquation = expressionEquation.trim();
    OffsetEquation equation = new OffsetEquation();
    if (expressionEquation.isEmpty()) {
      equation.addTerm('+', "0");
      return equation;
    }

    if (DependentTypesError.isExpressionError(expressionEquation)) {
      equation.error = expressionEquation;
      return equation;
    }

    String code = DependentTypesHelper.withoutLiteralContents(expressionEquation);
    int index = 0;
    while (index < code.length()) {
      char operator = code.charAt(index);
      if (operator == '-' || operator == '+') {
        index++;
      } else {
        operator = '+';
      }

      int endIndex = endOfTerm(code, index);
      equation.addSignedTerm(operator, expressionEquation.substring(index, endIndex));
      index = endIndex;
    }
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
   * <p>If node is an addition or subtraction node, then this method is called recursively on the
   * left and right-hand nodes and the two equations are added/subtracted to each other depending on
   * the value of op.
   *
   * <p>Otherwise, the returned equation is created by converting the node to a {@link
   * org.checkerframework.dataflow.expression.JavaExpression} and then added as a term to the
   * returned equation. If op is '-' then it is a subtracted term.
   *
   * @param node the Node from which to create an offset equation
   * @param factory an AnnotationProvider
   * @param op '+' or '-'
   * @return an offset equation from the Node
   */
  public static OffsetEquation createOffsetFromNode(
      Node node, AnnotationProvider factory, char op) {
    assert op == '+' || op == '-';
    OffsetEquation eq = new OffsetEquation();
    createOffsetFromNode(node, factory, eq, op);
    return eq;
  }

  /**
   * Updates an offset equation from a Node.
   *
   * @param node the Node from which to create an offset equation
   * @param factory an AnnotationProvider
   * @param eq an OffsetEquation to update
   * @param op '+' or '-'
   */
  private static void createOffsetFromNode(
      Node node, AnnotationProvider factory, OffsetEquation eq, char op) {
    JavaExpression je = JavaExpression.fromNode(node);
    if (je instanceof Unknown || je == null) {
      if (node instanceof NumericalAdditionNode nan) {
        createOffsetFromNode(nan.getLeftOperand(), factory, eq, op);
        createOffsetFromNode(nan.getRightOperand(), factory, eq, op);
      } else if (node instanceof NumericalSubtractionNode nsn) {
        createOffsetFromNode(nsn.getLeftOperand(), factory, eq, op);
        char other = op == '+' ? '-' : '+';
        createOffsetFromNode(nsn.getRightOperand(), factory, eq, other);
      } else {
        eq.error = node.toString();
      }
    } else if (signAppliesToAll(je)) {
      eq.addSignedTerm(op, je.toString());
    } else {
      eq.addTerm(op, je.toString());
    }
  }

  /**
   * Returns true if a sign at the start of the string representation of {@code je} would apply to
   * all of {@code je}. For example, returns true for {@code -x * y} and false for {@code -x + y}.
   *
   * @param je a Java expression
   * @return true if a sign at the start of {@code je} would apply to all of {@code je}
   */
  private static boolean signAppliesToAll(JavaExpression je) {
    if (je instanceof UnaryOperation unary) {
      return switch (unary.getOperationKind()) {
        case UNARY_MINUS, UNARY_PLUS -> true;
        default -> false;
      };
    }
    if (je instanceof BinaryOperation binary) {
      return switch (binary.getOperationKind()) {
        case MULTIPLY, DIVIDE, REMAINDER -> true;
        default -> false;
      };
    }
    return false;
  }
}
