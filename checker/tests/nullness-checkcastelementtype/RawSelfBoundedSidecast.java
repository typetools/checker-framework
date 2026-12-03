// A raw type whose type parameter is bounded by the raw type itself, such as `Raw` below, has a
// synthetic wildcard type argument whose bound is the raw type again.  Checking a sidecast whose
// type arguments include such a raw type must terminate.

@SuppressWarnings("rawtypes")
public class RawSelfBoundedSidecast {
  static class Raw<T extends Raw> {}

  static class Bounded<T extends Object> {}

  interface Shared<X, Y> {}

  interface A extends Shared<Raw, String> {}

  interface B<T> extends Shared<Raw, T> {}

  interface C extends Shared<Bounded, String> {}

  interface D<T> extends Shared<Bounded, T> {}

  B<String> rawSelfBounded(A a) {
    return (B<String>) a;
  }

  D<String> rawBounded(C c) {
    return (D<String>) c;
  }
}
