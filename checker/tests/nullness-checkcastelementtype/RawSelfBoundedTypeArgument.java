// A raw type whose type parameter is bounded by the raw type itself, such as `Raw` below, has a
// synthetic wildcard type argument whose bound is the raw type again.  Checking a cast whose type
// arguments include such a raw type must terminate.

@SuppressWarnings("rawtypes")
public class RawSelfBoundedTypeArgument {
  static class Raw<T extends Raw> {}

  static class Bounded<T extends Object> {}

  static class Shared<X, Y> {}

  static class B<T> extends Shared<Raw, T> {}

  static class C<T> extends Shared<Bounded, T> {}

  B<String> rawSelfBounded(Shared<Raw, String> s) {
    return (B<String>) s;
  }

  C<String> rawBounded(Shared<Bounded, String> s) {
    return (C<String>) s;
  }
}
