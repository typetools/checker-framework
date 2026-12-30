import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// Inference reduces a constraint such as H <: IHolder2<@NonNull B, B>, where the upper bound of H
// is an intersection type, by viewing H as an IHolder2 through one bound of the intersection.  These
// tests are about choosing that bound by qualifiers that are nested in the type arguments.
public class IntersectionViewNestedQualifiers {
  interface Box<T extends @Nullable Object> {}

  interface IHolder<E extends @Nullable Object> {}

  interface IHolder2<E1 extends @Nullable Object, E2 extends @Nullable Object> {}

  interface NullableElementNonNullElement
      extends IHolder2<List<@Nullable String>, List<@NonNull String>> {}

  interface NonNullElementNonNullElement
      extends IHolder2<List<@NonNull String>, List<@NonNull String>> {}

  interface NullableElementNullableElement
      extends IHolder2<List<@Nullable String>, List<@Nullable String>> {}

  interface NullableListNonNullList
      extends IHolder2<@Nullable List<@NonNull String>, @NonNull List<@NonNull String>> {}

  static <B extends @Nullable Object> void takeAnnotatedUse(IHolder2<@NonNull B, B> h) {}

  static <B extends @Nullable Object> void takeAnnotatedUseSecond(IHolder2<B, @NonNull B> h) {}

  static <B extends @Nullable Object> void takeAnnotatedUseAndBox(
      Box<B> b, IHolder2<@NonNull B, ?> h) {}

  // The use @NonNull B ignores only the primary annotation of the corresponding type argument.  The
  // first bound of H would give B both List<@Nullable String> and List<@NonNull String>, so
  // inference views H through the second bound.
  static <H extends NullableElementNonNullElement & NonNullElementNonNullElement>
      void testAnnotatedUse(H h) {
    takeAnnotatedUse(h);
    takeAnnotatedUseSecond(h);
  }

  // The conflicting qualifier comes from another argument rather than from the same view.
  static <H extends NullableElementNonNullElement & NonNullElementNonNullElement>
      void testAnnotatedUseOtherArgument(Box<List<@NonNull String>> b, H h) {
    takeAnnotatedUseAndBox(b, h);
  }

  // The type arguments of the first bound differ only in their primary annotations, one of which is
  // ignored, so they do not conflict.
  static <H extends NullableListNonNullList & NullableElementNonNullElement>
      void testAnnotatedUsePrimary(H h) {
    takeAnnotatedUse(h);
  }

  // The first argument makes B List<@NonNull String>, but the first type argument of both bounds is
  // List<@Nullable String>.
  static <H extends NullableElementNonNullElement & NullableElementNullableElement>
      void testAnnotatedUseError(Box<List<@NonNull String>> b, H h) {
    // :: error: [type.arguments.not.inferred]
    takeAnnotatedUseAndBox(b, h);
  }

  static class Outer<O extends @Nullable Object> {
    class Inner<I extends @Nullable Object> {}

    class PlainInner {}
  }

  interface NullableOuter<U extends @Nullable Object>
      extends IHolder<Outer<@Nullable String>.Inner<@Nullable U>> {}

  interface NonNullOuter<U extends @Nullable Object>
      extends IHolder<Outer<@NonNull String>.Inner<@NonNull U>> {}

  static <B extends @Nullable Object> B getInner(IHolder<Outer<@NonNull String>.Inner<B>> h) {
    throw new Error();
  }

  // The enclosing type Outer<@NonNull String> is fixed.  Only NonNullOuter<U> agrees with it, so
  // inference views H through that bound, which makes B @NonNull U.
  static <U extends @Nullable Object, H extends NullableOuter<U> & NonNullOuter<U>>
      void testFixedEnclosingType(H h) {
    getInner(h).toString();
  }

  static <U extends @Nullable Object, H extends NonNullOuter<U> & NullableOuter<U>>
      void testFixedEnclosingTypeReversed(H h) {
    getInner(h).toString();
  }

  interface Pair<P1 extends @Nullable Object, P2 extends @Nullable Object> {}

  interface NullablePairOuter<U extends @Nullable Object>
      extends IHolder<Outer<Pair<@Nullable U, @Nullable String>>.PlainInner> {}

  interface NonNullPairOuter<U extends @Nullable Object>
      extends IHolder<Outer<Pair<@NonNull U, @NonNull String>>.PlainInner> {}

  static <B extends @Nullable Object> B getPlainInner(
      IHolder<Outer<Pair<B, @NonNull String>>.PlainInner> h) {
    throw new Error();
  }

  // The enclosing type contains both the inference variable B and the fixed type argument @NonNull
  // String.
  static <U extends @Nullable Object, H extends NullablePairOuter<U> & NonNullPairOuter<U>>
      void testPartlyFixedEnclosingType(H h) {
    getPlainInner(h).toString();
  }

  interface SubPair<S1 extends @Nullable Object, S2 extends @Nullable Object>
      extends Pair<S1, S2> {}

  interface NullableSubPairArray<U extends @Nullable Object>
      extends IHolder<SubPair<@Nullable U, @NonNull String>[]> {}

  interface NonNullSubPairArray<U extends @Nullable Object>
      extends IHolder<SubPair<@NonNull U, @Nullable String>[]> {}

  static <B extends @Nullable Object> B getPairArray(
      IHolder<? extends Pair<B, @Nullable String>[]> h) {
    throw new Error();
  }

  // The component types of the arrays are of different classes.  The type argument @Nullable String
  // is fixed.  Only NonNullSubPairArray<U> agrees with it, so inference views H through that bound,
  // which makes B @NonNull U.
  static <U extends @Nullable Object, H extends NullableSubPairArray<U> & NonNullSubPairArray<U>>
      void testArrayOfSubclass(H h) {
    getPairArray(h).toString();
  }

  static <U extends @Nullable Object, H extends NonNullSubPairArray<U> & NullableSubPairArray<U>>
      void testArrayOfSubclassReversed(H h) {
    getPairArray(h).toString();
  }
}
