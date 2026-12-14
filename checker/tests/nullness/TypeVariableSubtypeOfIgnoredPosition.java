import java.util.function.Function;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// A type variable that is a subtype of a type with an ignored position.  B = U comes from a use
// with an explicit annotation, so it ignores annotations, and the type argument of S's upper bound
// Holder<B> is an ignored position.  The type hierarchy compares the type variable H with that
// bound through the upper bound of H, Holder<@Nullable U>, so the ignored position gets the
// annotations of the corresponding position of that upper bound.  The lower bound @Nullable U of B,
// from `nble`, then makes B @Nullable U.  If the upper bound of H is an intersection, then the
// ignored position gets the annotations of the corresponding position of the intersection's
// component Holder<@Nullable U>, or IHolder<@Nullable U>, which is not the first component.
//
// In `testIntersectionResolvedToGlb`, the two lambdas depend on each other:  S is an input variable
// of the first and an output variable of the second, and R is the reverse.  So inference resolves S
// before it reduces the body of the second lambda.  S has no lower bound then, so its instantiation
// is the greatest lower bound Holder<B> & I of its upper bounds, an intersection type whose
// position B is ignored.  When inference later replaces the instantiation of B by
// @Nullable U, the instantiation of S becomes Holder<@Nullable U> & I, and the second lambda can
// return nullableH as that type.
public class TypeVariableSubtypeOfIgnoredPosition {
  static class Box<T extends @Nullable Object> {}

  static class Holder<E extends @Nullable Object> {}

  static <B extends @Nullable Object, S extends Holder<B>> S holder(
      Box<@NonNull B> b, B other, S s) {
    return s;
  }

  static <B extends @Nullable Object, S extends Holder<? extends B>> S holderOfSubtype(
      Box<@NonNull B> b, B other, S s) {
    return s;
  }

  static <B extends @Nullable Object> void take(Box<@NonNull B> b, B other, Holder<B> h) {}

  static <T extends @Nullable Object> T id(T t) {
    return t;
  }

  static <U extends @Nullable Object, H extends Holder<@Nullable U>> void test(
      Box<@NonNull U> nonNullU, @Nullable U nble, H nullableH) {
    holder(nonNullU, nble, nullableH);
    H h = holder(nonNullU, nble, nullableH);
    holderOfSubtype(nonNullU, nble, nullableH);
    take(nonNullU, nble, id(nullableH));
  }

  interface I {}

  static <U extends @Nullable Object, H extends Holder<@Nullable U> & I> void testIntersection(
      Box<@NonNull U> nonNullU, @Nullable U nble, H nullableH) {
    holder(nonNullU, nble, nullableH);
    H h = holder(nonNullU, nble, nullableH);
    holderOfSubtype(nonNullU, nble, nullableH);
    take(nonNullU, nble, id(nullableH));
  }

  interface IHolder<E extends @Nullable Object> {}

  static <B extends @Nullable Object, S extends IHolder<B>> S iHolder(
      Box<@NonNull B> b, B other, S s) {
    return s;
  }

  static <B extends @Nullable Object, S extends IHolder<? extends B>> S iHolderOfSubtype(
      Box<@NonNull B> b, B other, S s) {
    return s;
  }

  static <U extends @Nullable Object, H extends I & IHolder<@Nullable U>>
      void testIntersectionSecondComponent(
          Box<@NonNull U> nonNullU, @Nullable U nble, H nullableH) {
    iHolder(nonNullU, nble, nullableH);
    H h = iHolder(nonNullU, nble, nullableH);
    iHolderOfSubtype(nonNullU, nble, nullableH);
  }

  interface IHolder2<E1 extends @Nullable Object, E2 extends @Nullable Object> {}

  interface NonNullIHolder2<U extends @Nullable Object>
      extends IHolder2<@NonNull U, @NonNull String> {}

  interface NullableIHolder2<U extends @Nullable Object>
      extends IHolder2<@Nullable U, @Nullable String> {}

  static <B extends @Nullable Object, S extends IHolder2<B, @Nullable String>> S iHolder2(
      Box<@NonNull B> b, B other, S s) {
    return s;
  }

  // Both components of the upper bound of H are subtypes of IHolder2, with different type
  // arguments.  Inference accepts H as a subtype of IHolder2<B, @Nullable String>.  Because
  // IHolder2
  // is an interface, the type hierarchy and inference compare only the primary annotations of each
  // component, so neither component's type arguments can make the comparison fail.
  static <U extends @Nullable Object, H extends NonNullIHolder2<U> & NullableIHolder2<U>>
      void testIntersectionTwoMatchingComponents(
          Box<@NonNull U> nonNullU, @Nullable U nble, H nullableH) {
    iHolder2(nonNullU, nble, nullableH);
  }

  static <B extends @Nullable Object, S extends Holder<B> & I, R extends @Nullable Object>
      void cycle(Box<@NonNull B> b, B other, Function<S, R> f1, Function<R, S> f2) {}

  static <B extends @Nullable Object, S extends I & IHolder<B>, R extends @Nullable Object>
      void iCycle(Box<@NonNull B> b, B other, Function<S, R> f1, Function<R, S> f2) {}

  static <U extends @Nullable Object, H extends Holder<@Nullable U> & I>
      void testIntersectionResolvedToGlb(Box<@NonNull U> nonNullU, @Nullable U nble, H nullableH) {
    cycle(nonNullU, nble, s -> s, r -> nullableH);
  }

  static <U extends @Nullable Object, H extends I & IHolder<@Nullable U>>
      void testIntersectionResolvedToGlbSecondComponent(
          Box<@NonNull U> nonNullU, @Nullable U nble, H nullableH) {
    iCycle(nonNullU, nble, s -> s, r -> nullableH);
  }

  // When the supertype is an interface, the type hierarchy compares a type variable whose upper
  // bound is an intersection by the primary annotations of the intersection's components alone.
  // So it accepts H as a subtype of IHolder2<B, @Nullable String>, though the type argument
  // @NonNull String of the component differs from @Nullable String, and inference does too.
  static <U extends @Nullable Object, H extends I & IHolder2<U, @NonNull String>>
      void testIntersectionInterfacePrimaryAnnotations(
          Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    iHolder2(nonNullU, nble, h);
  }

  static <B extends @Nullable Object> void takeIHolder2Array(
      Box<@NonNull B> b, B other, IHolder2<B, @Nullable String>[] a) {}

  static <B extends @Nullable Object, S extends IHolder2<B, @Nullable String>> S[] iHolder2Array(
      Box<@NonNull B> b, B other, S[] s) {
    return s;
  }

  // An array of a type variable whose upper bound is an intersection.  The type hierarchy compares
  // the component type H with IHolder2<B, @Nullable String> as above, so inference must compare
  // it by every component of the bound of H, not only by the first one.
  static <U extends @Nullable Object, H extends NonNullIHolder2<U> & NullableIHolder2<U>>
      void testArrayOfIntersection(Box<@NonNull U> nonNullU, @Nullable U nble, H[] hs) {
    takeIHolder2Array(nonNullU, nble, hs);
    iHolder2Array(nonNullU, nble, hs);
  }

  static <U extends @Nullable Object, H extends NullableIHolder2<U> & NonNullIHolder2<U>>
      void testArrayOfIntersectionReversed(Box<@NonNull U> nonNullU, @Nullable U nble, H[] hs) {
    takeIHolder2Array(nonNullU, nble, hs);
    iHolder2Array(nonNullU, nble, hs);
  }
}
