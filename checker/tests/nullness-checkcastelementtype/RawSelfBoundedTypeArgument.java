// A raw type whose type parameter is bounded by the raw type itself, such as `Raw` below, has a
// synthetic wildcard type argument whose bound is the raw type again.  Checking a cast whose type
// arguments include such a raw type must terminate.

import java.util.List;

@SuppressWarnings("rawtypes")
public class RawSelfBoundedTypeArgument {
  static class Raw<T extends Raw> {}

  static class Child<T extends Child> extends Raw<T> {}

  // Comparing `Child` with the bound `Raw` of the wildcard views `Child` as an instance of `Raw`.
  List<? extends Raw> rawSelfBoundedWildcardUpcast(List<Child> l) {
    return (List<? extends Raw>) l;
  }

  static class Bounded<T extends Object> {}

  static class Outer<X> {
    class Inner {}
  }

  // The bound of the type parameter of the raw type `RawEnclosing` refers to `RawEnclosing` again,
  // through the type argument of an enclosing type.
  static class RawEnclosing<T extends Outer<RawEnclosing>.Inner> {}

  static class Shared<X, Y> {}

  static class B<T> extends Shared<Raw, T> {}

  static class C<T> extends Shared<Bounded, T> {}

  static class D<T> extends Shared<RawEnclosing, T> {}

  B<String> rawSelfBounded(Shared<Raw, String> s) {
    return (B<String>) s;
  }

  C<String> rawBounded(Shared<Bounded, String> s) {
    return (C<String>) s;
  }

  Shared<RawEnclosing, String> rawEnclosingSelfBoundedUpcast(Shared<RawEnclosing, String> s) {
    return (Shared<RawEnclosing, String>) s;
  }

  D<String> rawEnclosingSelfBoundedDowncast(Shared<RawEnclosing, String> s) {
    return (D<String>) s;
  }
}
