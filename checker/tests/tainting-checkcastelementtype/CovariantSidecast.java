import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.Covariant;

// Sidecasts from a class whose type parameter is declared @Covariant.
public class CovariantSidecast {
  @Covariant(0)
  interface View<T> {}

  interface Pair<X, Y> {}

  @Covariant(0)
  interface ClassA<T> extends View<Pair<Class<T>, @Untainted String>> {}

  interface ClassB<U> extends View<Pair<Class<String>, U>> {
    void set(U value);
  }

  // The second type argument of Pair fixes U.  The type argument of Class does not matter.
  void varyingOnlyWithinClass(ClassA<@Tainted String> a) {
    ClassB<@Untainted String> b = (ClassB<@Untainted String>) a;
    // :: warning: [cast.unsafe]
    ClassB<@Tainted String> b2 = (ClassB<@Tainted String>) a;
  }

  interface WithinClassB<U> extends View<Pair<Class<U>, @Untainted String>> {
    void set(U value);
  }

  // U occurs only within Class, and the value of `a` can be a `ClassA<@Untainted String>` and a
  // `WithinClassB<@Untainted String>`.
  void determinedOnlyWithinClass(ClassA<@Tainted String> a) {
    // :: warning: [cast.unsafe]
    WithinClassB<@Tainted String> b = (WithinClassB<@Tainted String>) a;
  }

  interface OverwrittenB<U> extends View<Pair<Class<U>, @Untainted U>> {
    void set(U value);
  }

  // The occurrence of U outside Class does not determine the qualifier of U.
  void overwrittenOutsideClass(ClassA<@Tainted String> a) {
    // :: warning: [cast.unsafe]
    OverwrittenB<@Tainted String> b = (OverwrittenB<@Tainted String>) a;
  }

  interface Cell<T> {}

  @Covariant(0)
  interface CellA<T> extends View<Pair<Cell<T>, @Untainted String>> {}

  interface CellB<U> extends View<Pair<Cell<String>, U>> {}

  // The type argument of Cell, unlike that of Class, matters.
  void varyingWithinInvariant(CellA<@Tainted String> a) {
    // :: warning: [cast.unsafe]
    CellB<@Untainted String> b = (CellB<@Untainted String>) a;
  }

  static class Outer<T> {
    class Inner {}
  }

  @Covariant(0)
  static class CovOuter<T> {
    class Inner {}
  }

  @Covariant(0)
  interface C<T> extends View<T> {}

  interface B<T> extends View<T> {
    void set(T value);
  }

  // The value of `c` can be a `B<Outer<@Tainted String>.Inner>`, whose type argument the wildcard
  // does not contain.
  void wildcardLowerBoundEnclosingType(C<Outer<@Tainted String>.@Untainted Inner> c) {
    // :: warning: [cast.unsafe]
    Object o = (B<? super Outer<@Untainted String>.@Untainted Inner>) c;
    Object o2 = (B<? super Outer<@Tainted String>.@Untainted Inner>) c;
  }

  // The downcast analogue of wildcardLowerBoundEnclosingType.
  void wildcardLowerBoundEnclosingTypeDowncast(View<Outer<@Tainted String>.@Untainted Inner> v) {
    // :: warning: [cast.unsafe]
    Object o = (B<? super Outer<@Untainted String>.@Untainted Inner>) v;
    Object o2 = (B<? super Outer<@Tainted String>.@Untainted Inner>) v;
  }

  // The value of `c` can be a `B<CovOuter<@Untainted String>.Inner>`, and B is not covariant.
  void covariantEnclosingType(C<CovOuter<@Untainted String>.@Untainted Inner> c) {
    // :: warning: [cast.unsafe]
    Object o = (B<CovOuter<@Tainted String>.@Untainted Inner>) c;
    // ReadB is covariant, so the value can be widened.
    Object o2 = (ReadB<CovOuter<@Tainted String>.@Untainted Inner>) c;
  }

  @Covariant(0)
  interface ReadB<T> extends View<T> {}
}
