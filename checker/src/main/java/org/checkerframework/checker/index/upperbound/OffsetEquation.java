package org.checkerframework.checker.index.upperbound;

import java.util.ArrayList;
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
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.framework.util.dependenttypes.DependentTypesError;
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

  /** Mutable list of terms that have been added to this. */
  private final List<String> addedTerms;

  /** Mutable list of terms that have been subtracted from this. */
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

    if (intValue != that.intValue) {
      return false;
    }
    if (addedTerms.size() != that.addedTerms.size()
        || !addedTerms.containsAll(that.addedTerms)
        || !that.addedTerms.containsAll(addedTerms)) {
      return false;
    }
    if (subtractedTerms.size() != that.subtractedTerms.size()
        || !subtractedTerms.containsAll(that.subtractedTerms)
        || !that.subtractedTerms.containsAll(subtractedTerms)) {
      return false;
    }
    return error != null ? error.equals(that.error) : that.error == null;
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
    List<String> sortedAdds = new ArrayList<>(addedTerms);
    Collections.sort(sortedAdds);

    List<String> sortedSubs = new ArrayList<>(subtractedTerms);
    Collections.sort(sortedSubs);

    String adds = String.join(" + ", sortedAdds);
    String minus = String.join(" - ", sortedSubs);
    if (sortedSubs.size() == 1 && sortedAdds.isEmpty()) {
      minus = "-" + minus;
    } else if (!sortedSubs.isEmpty()) {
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
   * Returns true if this equation is known to be less than or equal to the other equation, given
   * that some sequences have the same length. For example, if {@code a} and {@code b} have the same
   * length, then {@code "a.length - 1"} is less than or equal to {@code "b.length - 1"}.
   *
   * @param other equation
   * @param haveSameLength returns true if its two arguments, a sequence in this equation and a
   *     sequence in {@code other}, have the same length
   * @return true if this equation is known to be less than or equal to the other equation
   */
  /*package-private*/ boolean lessThanOrEqualUpToSameLen(
      OffsetEquation other, BiPredicate<String, String> haveSameLength) {
    return lessThanOrEqual(other)
        || (!hasError()
            && !other.hasError()
            && intValue <= other.intValue
            && termsMatch(addedTerms, other.addedTerms, haveSameLength)
            && termsMatch(subtractedTerms, other.subtractedTerms, haveSameLength));
  }

  /**
   * Returns true if the terms in the two lists can be paired such that the terms in each pair are
   * equal, according to {@link #termsAreEqual}.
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
    List<String> unmatched = new ArrayList<>(terms2);
    for (String term1 : terms1) {
      boolean matched = false;
      for (int i = 0; i < unmatched.size(); i++) {
        if (termsAreEqual(term1, unmatched.get(i), haveSameLength)) {
          unmatched.remove(i);
          matched = true;
          break;
        }
      }
      if (!matched) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the two terms are the same expression, or if they are the lengths of two
   * sequences that have the same length.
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
    for (String suffix : new String[] {".length", ".length()"}) {
      if (term1.endsWith(suffix) && term2.endsWith(suffix)) {
        return haveSameLength.test(
            term1.substring(0, term1.length() - suffix.length()),
            term2.substring(0, term2.length() - suffix.length()));
      }
    }
    return false;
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
    if (operator == '-' && term.equals("2147483648")) {
      addInt(-2147483648);
      return;
    }
    if (isIntLiteral(term)) {
      int literal;
      try {
        literal = Integer.parseInt(term);
      } catch (NumberFormatException e) {
        // The literal is outside the range of int, so it cannot be represented.
        error = term;
        return;
      }
      addInt(operator == '-' ? -1 * literal : literal);
      return;
    }
    if (operator == '-') {
      if (addedTerms.contains(term)) {
        addedTerms.remove(term);
      } else {
        subtractedTerms.add(term);
      }
    } else if (operator == '+') {
      if (subtractedTerms.contains(term)) {
        subtractedTerms.remove(term);
      } else {
        addedTerms.add(term);
      }
    } else {
      assert false;
    }
  }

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
    if (indexOfEither(expressionEquation, '-', '+', 0) == -1) {
      equation.addTerm('+', expressionEquation);
      return equation;
    }

    int index = 0;
    while (index < expressionEquation.length()) {
      char operator = expressionEquation.charAt(index);
      if (operator == '-' || operator == '+') {
        index++;
      } else {
        operator = '+';
      }

      int endIndex = indexOfEither(expressionEquation, '-', '+', index);
      String subexpression;
      if (endIndex == -1) {
        endIndex = expressionEquation.length();
        subexpression = expressionEquation.substring(index);
      } else {
        subexpression = expressionEquation.substring(index, endIndex);
      }

      equation.addTerm(operator, subexpression);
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
   * Returns the first index of a or b in string, at or after index, or -1 if neither char occurs in
   * string at or after index.
   *
   * @param string the string to search in
   * @param a a character to search for
   * @param b another character to search for
   * @param index the index at which to start the search
   * @return the first index of a or b in string at or after index, or -1 if neither char occurs
   */
  private static int indexOfEither(String string, char a, char b, int index) {
    int aIndex = string.indexOf(a, index);
    int bIndex = string.indexOf(b, index);
    if (aIndex == -1) {
      return bIndex;
    } else if (bIndex == -1) {
      return aIndex;
    } else {
      return Math.min(aIndex, bIndex);
    }
  }

  /**
   * If node is an int value known at compile time, then the returned equation is just the int value
   * or, if op is '-', the returned equation is the negation of the int value.
   *
   * <p>Otherwise, null is returned.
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
    } else {
      eq.addTerm(op, je.toString());
    }
  }
}
