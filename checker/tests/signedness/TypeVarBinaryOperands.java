import java.io.Serializable;
import java.util.List;
import java.util.Objects;
import org.checkerframework.checker.signedness.qual.Signed;
import org.checkerframework.checker.signedness.qual.Unsigned;

// Binary numeric promotion unboxes an operand whose type is a type variable bounded by a primitive
// wrapper, so such an operand is treated like the corresponding primitive.
public class TypeVarBinaryOperands {
  <T extends Character> int charDivide(T c) {
    return c / 2;
  }

  <T extends Character> long charDivideWidenedToLong(T c) {
    return c / 2L;
  }

  // The type of l.get(0) is a captured type variable whose upper bound is Character.
  int capturedCharDivide(List<? extends Character> l) {
    return l.get(0) / 2;
  }

  void capturedUnsignedDivide(List<? extends @Unsigned Integer> l) {
    // :: error: [operation.unsignedlhs]
    int quotient = l.get(0) / 2;
  }

  <T extends @Unsigned Integer> void unsignedDivide(T i) {
    // :: error: [operation.unsignedlhs]
    int quotient = i / 2;
  }

  <T extends @Unsigned Integer & Comparable<Integer>> void unsignedDivideIntersection(T i) {
    // :: error: [operation.unsignedlhs]
    int quotient = i / 2;
  }

  <T extends @Signed Integer, U extends @Unsigned Integer> void mixed(T t, U u) {
    // :: error: [operation.mixed.unsignedrhs]
    int sum = t + u;
  }

  <T extends @Unsigned Integer> void numericEquality(T u, @Signed int i) {
    // :: error: [comparison.mixed.unsignedlhs]
    boolean b = u == i;
  }

  // An equality test of two reference operands compares references and does not unbox them.
  <T extends @Unsigned Integer> boolean referenceEquality(T u, @Signed Integer s) {
    // :: error: [comparison.mixed.unsignedlhs]
    return u == s;
  }

  <T extends @Unsigned Integer> boolean referenceEqualityRhs(@Signed Integer s, T u) {
    // :: error: [comparison.mixed.unsignedrhs]
    return s != u;
  }

  // The bound of T is not a primitive wrapper, so t might be a String, and a comparison of t with u
  // does not mix signedness.
  <T extends Serializable> boolean serializableEquality(T t, @Unsigned Integer u) {
    return t == u;
  }

  <T extends Number> boolean numberEquality(T t, @Unsigned Integer u) {
    return t != u;
  }

  // A Float is not integral, so a comparison of t with u does not mix signedness.
  <T extends Float> boolean floatEquality(T t, @Unsigned Object u) {
    return t == u;
  }

  <T extends Double> boolean doubleObjectsEquals(T t, @Unsigned Object u) {
    return Objects.equals(t, u);
  }

  boolean capturedComparableEquality(List<? extends Comparable<Integer>> l, @Unsigned Integer u) {
    return l.get(0) == u;
  }

  <T extends @Unsigned Integer> boolean equalsMethod(T u, @Signed Integer s) {
    // :: error: [comparison.mixed.unsignedlhs]
    return u.equals(s);
  }

  <T extends @Unsigned Integer> boolean objectsEquals(T u, @Signed Integer s) {
    // :: error: [comparison.mixed.unsignedlhs]
    return Objects.equals(u, s);
  }

  <T extends @Unsigned Integer> boolean objectsEqualsRhs(@Signed Integer s, T u) {
    // :: error: [comparison.mixed.unsignedrhs]
    return Objects.equals(s, u);
  }

  <T extends Serializable> boolean serializableObjectsEquals(T t, @Unsigned Integer u) {
    return Objects.equals(t, u);
  }

  <T extends @Unsigned Integer> void compoundDivide(int x, T t) {
    // :: error: [compound.assignment] :: error: [compound.assignment.unsigned.expression]
    x /= t;
  }
}
