// The run-time class of a generic array creation is an array of the erasure of the component type.
// So an array element whose type is a union type need not have the type of any alternative, and an
// array element whose type is a type variable need not have every bound of the type variable.
// Therefore, an @Interned annotation on the declaration of an alternative or of a secondary bound
// does not permit a comparison of an array element.

import org.checkerframework.checker.interning.qual.Interned;

// This test is about comparisons, not about whether the qualifiers on uses of the @Interned types
// are valid.
@SuppressWarnings("interning:annotations.on.use")
public class ArrayElementComparison {

  static class Base extends RuntimeException {}

  static @Interned class E1 extends Base {}

  static @Interned class E2 extends Base {}

  @Interned interface Canonical {}

  @SafeVarargs
  static <T> T[] pack(T... values) {
    return values;
  }

  // The run-time class of `a` is `Base[]`, so an element of it can be a `Base` that is neither an
  // `E1` nor an `E2`, stored through an expression of type `Base[]`.
  boolean unionElement(Runnable r, Object other) {
    try {
      r.run();
    } catch (E1 | E2 e) {
      var a = pack(e);
      // :: error: [not.interned]
      return a[0] == other;
    }
    return false;
  }

  boolean unionParameter(Runnable r, Object other) {
    try {
      r.run();
    } catch (E1 | E2 e) {
      return (e) == other;
    }
    return false;
  }

  // The run-time class of `a` can be `Number[]`, so an element of it can be a `Number` that is not
  // a `Canonical`, stored through an expression of type `Number[]`.
  <T extends Number & Canonical> boolean typeVariableElement(T[] a, Object other) {
    // :: error: [not.interned]
    return a[0] == other;
  }

  // An element of the array has the erasure of `T`, which is an @Interned class.
  <T extends E1 & Runnable> boolean internedErasureElement(T[] a, Object other) {
    return a[0] == other;
  }

  <T extends Number & Canonical> boolean typeVariable(T value, Object other) {
    return value == other;
  }
}
