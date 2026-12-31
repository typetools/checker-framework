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

  static <B extends @Nullable Object> void takeIHolder2(
      Box<@NonNull B> b, B other, IHolder2<B, @Nullable String> h) {}

  // Inference reduces H <: IHolder2<B, @Nullable String> by viewing H as an IHolder2 through a
  // component of the upper bound of H.  Only the second component, NullableIHolder2<U>, agrees
  // with the type argument @Nullable String, and it makes B @Nullable U, as `nble` requires.
  static <U extends @Nullable Object, H extends NonNullIHolder2<U> & NullableIHolder2<U>>
      void testIntersectionAgreeingComponent(Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takeIHolder2(nonNullU, nble, h);
  }

  static <U extends @Nullable Object, H extends NullableIHolder2<U> & NonNullIHolder2<U>>
      void testIntersectionAgreeingComponentReversed(
          Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takeIHolder2(nonNullU, nble, h);
  }

  interface NullableNonNullIHolder2<U extends @Nullable Object>
      extends IHolder2<@Nullable U, @NonNull String> {}

  interface NonNullNullableIHolder2<U extends @Nullable Object>
      extends IHolder2<@NonNull U, @Nullable String> {}

  // Only the second component, NonNullNullableIHolder2<U>, agrees with the type argument
  // @Nullable String, but it would make B @NonNull U, which conflicts with the lower bound
  // @Nullable U of B, from `nble`.  So inference views H through the first component, which makes
  // B @Nullable U.  The type hierarchy accepts H as a subtype of IHolder2<@Nullable U, @Nullable
  // String> because IHolder2 is an interface, so it compares only primary annotations.
  static <
          U extends @Nullable Object,
          H extends NullableNonNullIHolder2<U> & NonNullNullableIHolder2<U>>
      void testIntersectionAgreeingComponentInconsistent(
          Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takeIHolder2(nonNullU, nble, h);
  }

  static <
          U extends @Nullable Object,
          H extends NonNullNullableIHolder2<U> & NullableNonNullIHolder2<U>>
      void testIntersectionAgreeingComponentInconsistentReversed(
          Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takeIHolder2(nonNullU, nble, h);
  }

  interface Pair<P1 extends @Nullable Object, P2 extends @Nullable Object> {}

  interface NonNullPairIHolder2<U extends @Nullable Object>
      extends IHolder2<Pair<@NonNull U, @NonNull String>, @NonNull String> {}

  interface NullablePairIHolder2<U extends @Nullable Object>
      extends IHolder2<Pair<@Nullable U, @Nullable String>, @NonNull String> {}

  static <B extends @Nullable Object> void takePairIHolder2(
      Box<@NonNull B> b, B other, IHolder2<Pair<B, @Nullable String>, @NonNull String> h) {}

  // The first type argument of IHolder2<Pair<B, @Nullable String>, @NonNull String> contains the
  // inference variable B, but its type argument @Nullable String is fixed.  Only the second
  // component, NullablePairIHolder2<U>, agrees with that fixed type argument, so inference views H
  // through it, which makes B @Nullable U.
  static <U extends @Nullable Object, H extends NonNullPairIHolder2<U> & NullablePairIHolder2<U>>
      void testIntersectionAgreeingNestedArgument(Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takePairIHolder2(nonNullU, nble, h);
  }

  static <U extends @Nullable Object, H extends NullablePairIHolder2<U> & NonNullPairIHolder2<U>>
      void testIntersectionAgreeingNestedArgumentReversed(
          Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takePairIHolder2(nonNullU, nble, h);
  }

  interface NonNullUNullableStringPairIHolder2<U extends @Nullable Object>
      extends IHolder2<Pair<@NonNull U, @Nullable String>, @NonNull String> {}

  // As testIntersectionAgreeingNestedArgument, but both components agree with the fixed type
  // argument @Nullable String of Pair<B, @Nullable String>.  The first component would make B
  // @NonNull U, which conflicts with the lower bound @Nullable U of B, from `nble`, so inference
  // views H through the second component.
  static <
          U extends @Nullable Object,
          H extends NonNullUNullableStringPairIHolder2<U> & NullablePairIHolder2<U>>
      void testIntersectionAgreeingNestedArgumentInconsistent(
          Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takePairIHolder2(nonNullU, nble, h);
  }

  static <
          U extends @Nullable Object,
          H extends NullablePairIHolder2<U> & NonNullUNullableStringPairIHolder2<U>>
      void testIntersectionAgreeingNestedArgumentInconsistentReversed(
          Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takePairIHolder2(nonNullU, nble, h);
  }

  interface NonNullPairArrayIHolder2<U extends @Nullable Object>
      extends IHolder2<Pair<@NonNull U, @NonNull String>[], @NonNull String> {}

  interface NullablePairArrayIHolder2<U extends @Nullable Object>
      extends IHolder2<Pair<@Nullable U, @Nullable String>[], @NonNull String> {}

  static <B extends @Nullable Object> void takePairArrayIHolder2(
      Box<@NonNull B> b, B other, IHolder2<Pair<B, @Nullable String>[], @NonNull String> h) {}

  // As testIntersectionAgreeingNestedArgument, but the type argument that contains B is an array.
  // Only the second component, NullablePairArrayIHolder2<U>, agrees with the fixed type argument
  // @Nullable String of the array's component type, so inference views H through it, which makes B
  // @Nullable U.
  static <
          U extends @Nullable Object,
          H extends NonNullPairArrayIHolder2<U> & NullablePairArrayIHolder2<U>>
      void testIntersectionAgreeingArrayArgument(Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takePairArrayIHolder2(nonNullU, nble, h);
  }

  static <
          U extends @Nullable Object,
          H extends NullablePairArrayIHolder2<U> & NonNullPairArrayIHolder2<U>>
      void testIntersectionAgreeingArrayArgumentReversed(
          Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takePairArrayIHolder2(nonNullU, nble, h);
  }

  static <B extends @Nullable Object> void takeIHolder2First(
      IHolder2<B, @Nullable String> h, Box<@NonNull B> b, B other) {}

  static <B extends @Nullable Object> void takeIHolder2AndB(IHolder2<B, @Nullable String> h, B b) {}

  // As above, but the intersection-typed argument comes before the argument that gives B the lower
  // bound @Nullable U, so inference reduces H <: IHolder2<B, @Nullable String> before B has that
  // lower bound.  Inference must still view H through the first component.
  static <
          U extends @Nullable Object,
          H extends NullableNonNullIHolder2<U> & NonNullNullableIHolder2<U>>
      void testIntersectionAgreeingComponentInconsistentFirst(
          Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takeIHolder2First(h, nonNullU, nble);
    takeIHolder2AndB(h, nble);
  }

  static <
          U extends @Nullable Object,
          H extends NonNullNullableIHolder2<U> & NullableNonNullIHolder2<U>>
      void testIntersectionAgreeingComponentInconsistentFirstReversed(
          Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takeIHolder2First(h, nonNullU, nble);
    takeIHolder2AndB(h, nble);
  }

  // The argument null gives B the qualifier lower bound @Nullable, rather than a lower bound that
  // is a type.  Only the first component, NullableNonNullIHolder2<U>, makes B a @Nullable type, so
  // inference views H through it.
  static <
          U extends @Nullable Object,
          H extends NullableNonNullIHolder2<U> & NonNullNullableIHolder2<U>>
      void testIntersectionAgreeingComponentInconsistentNull(H h) {
    takeIHolder2AndB(h, null);
  }

  static <
          U extends @Nullable Object,
          H extends NonNullNullableIHolder2<U> & NullableNonNullIHolder2<U>>
      void testIntersectionAgreeingComponentInconsistentNullReversed(H h) {
    takeIHolder2AndB(h, null);
  }

  static <B extends @Nullable Object> void takeTwoIHolder2s(
      IHolder2<B, @Nullable String> h1, IHolder2<B, @Nullable String> h2) {}

  // Two arguments whose types are type variables with intersection upper bounds.  Both components
  // of the upper bound of K make B @Nullable U, so the view of K does not depend on the bounds of
  // B, and inference reduces K <: IHolder2<B, @Nullable String> without deferring it.  Then B has
  // the bound @Nullable U whichever argument comes first, and inference views H through its
  // second component.
  static <
          U extends @Nullable Object,
          H extends NonNullNullableIHolder2<U> & NullableIHolder2<U>,
          K extends NullableNonNullIHolder2<U> & NullableIHolder2<U>>
      void testTwoIntersections(H h, K k) {
    takeTwoIHolder2s(h, k);
    takeTwoIHolder2s(k, h);
  }

  interface NonNullOuterPairIHolder2<U extends @Nullable Object>
      extends IHolder2<@NonNull Pair<@Nullable U, @Nullable String>, @NonNull String> {}

  interface NullableOuterPairIHolder2<U extends @Nullable Object>
      extends IHolder2<@Nullable Pair<@Nullable U, @Nullable String>, @NonNull String> {}

  static <B extends @Nullable Object> void takeNullableOuterPairIHolder2(
      Box<@NonNull B> b,
      B other,
      IHolder2<@Nullable Pair<B, @Nullable String>, @NonNull String> h) {}

  // The type argument @Nullable Pair<B, @Nullable String> contains the inference variable B, but
  // its primary annotation @Nullable is fixed.  Only the second component,
  // NullableOuterPairIHolder2<U>, agrees with it, so inference views H through that component.
  static <
          U extends @Nullable Object,
          H extends NonNullOuterPairIHolder2<U> & NullableOuterPairIHolder2<U>>
      void testIntersectionAgreeingOuterAnnotation(
          Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takeNullableOuterPairIHolder2(nonNullU, nble, h);
  }

  static <
          U extends @Nullable Object,
          H extends NullableOuterPairIHolder2<U> & NonNullOuterPairIHolder2<U>>
      void testIntersectionAgreeingOuterAnnotationReversed(
          Box<@NonNull U> nonNullU, @Nullable U nble, H h) {
    takeNullableOuterPairIHolder2(nonNullU, nble, h);
  }

  // Both components of the upper bound of H are subtypes of IHolder2.  Inference accepts H as a
  // subtype of IHolder2<B, @Nullable String>.  Because IHolder2 is an interface, the type hierarchy
  // compares only the primary annotations of each component, so it accepts H whatever the type
  // arguments are.
  static <U extends @Nullable Object, H extends NonNullIHolder2<U> & NullableIHolder2<U>>
      void testIntersectionTwoMatchingComponents(
          Box<@NonNull U> nonNullU, @Nullable U nble, H nullableH) {
    iHolder2(nonNullU, nble, nullableH);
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
  // it by every component of the bound of H, not only by the first one.  In the call of `id(hs)`,
  // inference compares the proper types H[] and IHolder2<@Nullable U, @Nullable String>[], the
  // upper bound of the result of `id` after B gets @Nullable U, through the ignored position B.
  static <U extends @Nullable Object, H extends NonNullIHolder2<U> & NullableIHolder2<U>>
      void testArrayOfIntersection(Box<@NonNull U> nonNullU, @Nullable U nble, H[] hs) {
    takeIHolder2Array(nonNullU, nble, hs);
    takeIHolder2Array(nonNullU, nble, id(hs));
    iHolder2Array(nonNullU, nble, hs);
  }

  static <U extends @Nullable Object, H extends NullableIHolder2<U> & NonNullIHolder2<U>>
      void testArrayOfIntersectionReversed(Box<@NonNull U> nonNullU, @Nullable U nble, H[] hs) {
    takeIHolder2Array(nonNullU, nble, hs);
    takeIHolder2Array(nonNullU, nble, id(hs));
    iHolder2Array(nonNullU, nble, hs);
  }

  static <B extends @Nullable Object> Box<B> boxOf(IHolder2<B, @Nullable String> h) {
    throw new Error();
  }

  static <B extends @Nullable Object> void takeBoxes(Box<B> b1, Box<B> b2) {}

  interface Supplier<T extends @Nullable Object> {
    T get(String s);
  }

  static <B extends @Nullable Object> void takeSupplier(
      IHolder2<B, @Nullable String> h, Supplier<B> f) {}

  // Only a constraint that inference reduces after the constraint H <: IHolder2<B, @Nullable
  // String> requires that B be @Nullable U:  in the call of `takeBoxes`, the constraint on the
  // result of `boxOf`, and in the call of `takeSupplier`, the constraint on the body of the
  // implicitly typed lambda.  Both components of the upper bound of H agree with the type argument
  // @Nullable String, but only the second component, NullableIHolder2<U>, makes B @Nullable U.
  static <U extends @Nullable Object, H extends NonNullNullableIHolder2<U> & NullableIHolder2<U>>
      void testIntersectionLaterConstraint(Box<@Nullable U> nullableU, @Nullable U nble, H h) {
    takeBoxes(nullableU, boxOf(h));
    takeSupplier(h, s -> nble);
  }

  // As above, but only the first component, NullableNonNullIHolder2<U>, makes B @Nullable U, and
  // only the second component agrees with the type argument @Nullable String.
  static <
          U extends @Nullable Object,
          H extends NullableNonNullIHolder2<U> & NonNullNullableIHolder2<U>>
      void testIntersectionLaterConstraintInconsistent(
          Box<@Nullable U> nullableU, @Nullable U nble, H h) {
    takeBoxes(nullableU, boxOf(h));
    takeSupplier(h, s -> nble);
  }

  static <B extends @Nullable Object> void takeIHolder2Extends(
      Box<B> b, IHolder2<? extends B, @Nullable String> h) {}

  static <B extends @Nullable Object> void takeIHolder2Super(
      Box<B> b, IHolder2<? super B, @Nullable String> h) {}

  // The inference variable B is the bound of a wildcard.  Both components of the upper bound of H
  // agree with the type argument @Nullable String.  The first argument makes B @NonNull U, and only
  // the second component, NonNullNullableIHolder2<U>, has a type argument that `? extends @NonNull
  // U` contains.
  static <U extends @Nullable Object, H extends NullableIHolder2<U> & NonNullNullableIHolder2<U>>
      void testIntersectionExtendsWildcard(Box<@NonNull U> nonNullU, H h) {
    takeIHolder2Extends(nonNullU, h);
  }

  // As above, but only the first component, NonNullIHolder2<U>, has a type argument that `? extends
  // @NonNull U` contains, and only the second component agrees with the type argument @Nullable
  // String.
  static <U extends @Nullable Object, H extends NonNullIHolder2<U> & NullableIHolder2<U>>
      void testIntersectionExtendsWildcardInconsistent(Box<@NonNull U> nonNullU, H h) {
    takeIHolder2Extends(nonNullU, h);
  }

  // The first argument makes B @Nullable U, and only the second component, NullableIHolder2<U>, has
  // a type argument that `? super @Nullable U` contains.
  static <U extends @Nullable Object, H extends NonNullNullableIHolder2<U> & NullableIHolder2<U>>
      void testIntersectionSuperWildcard(Box<@Nullable U> nullableU, H h) {
    takeIHolder2Super(nullableU, h);
  }

  static <B extends @Nullable Object> void takePairIHolder2Extends(
      Box<B> b, IHolder2<? extends Pair<B, @Nullable String>, @NonNull String> h) {}

  static <B extends @Nullable Object> void takePairIHolder2Super(
      Box<B> b, IHolder2<? super Pair<B, @Nullable String>, @NonNull String> h) {}

  // The inference variable B is nested within the bound of a wildcard.  The first argument makes B
  // @Nullable U, and only the second component, NullablePairIHolder2<U>, is consistent with that.
  static <
          U extends @Nullable Object,
          H extends NonNullUNullableStringPairIHolder2<U> & NullablePairIHolder2<U>>
      void testIntersectionNestedInWildcard(Box<@Nullable U> nullableU, H h) {
    takePairIHolder2Extends(nullableU, h);
    takePairIHolder2Super(nullableU, h);
  }

  interface SubPair<P1 extends @Nullable Object, P2 extends @Nullable Object>
      extends Pair<P1, P2> {}

  interface NonNullUSubPairIHolder2<U extends @Nullable Object>
      extends IHolder2<SubPair<@NonNull U, @Nullable String>, @NonNull String> {}

  interface NullableUSubPairIHolder2<U extends @Nullable Object>
      extends IHolder2<SubPair<@Nullable U, @Nullable String>, @NonNull String> {}

  // As above, but the type argument of each component is a subtype of the wildcard's bound that is
  // of a different class.
  static <
          U extends @Nullable Object,
          H extends NonNullUSubPairIHolder2<U> & NullableUSubPairIHolder2<U>>
      void testIntersectionSubclassNestedInWildcard(Box<@Nullable U> nullableU, H h) {
    takePairIHolder2Extends(nullableU, h);
  }

  interface NullableUNonNullStringPairIHolder2<U extends @Nullable Object>
      extends IHolder2<Pair<@Nullable U, @NonNull String>, @NonNull String> {}

  interface NullableUNonNullStringSubPairIHolder2<U extends @Nullable Object>
      extends IHolder2<SubPair<@Nullable U, @NonNull String>, @NonNull String> {}

  static <B extends @Nullable Object> B getPairExtends(
      IHolder2<? extends Pair<B, @Nullable String>, @NonNull String> h) {
    throw new Error();
  }

  static <B extends @Nullable Object> B getPairSuper(
      IHolder2<? super Pair<B, @Nullable String>, @NonNull String> h) {
    throw new Error();
  }

  static <B extends @Nullable Object> B getSubPairSuper(
      IHolder2<? super SubPair<B, @Nullable String>, @NonNull String> h) {
    throw new Error();
  }

  // The bound of the wildcard contains the inference variable B, but its type argument @Nullable
  // String is fixed.  Only the second component, NonNullUNullableStringPairIHolder2<U>, agrees with
  // that fixed type argument, so inference views H through it, which makes B @NonNull U.
  static <
          U extends @Nullable Object,
          H extends NullableUNonNullStringPairIHolder2<U> & NonNullUNullableStringPairIHolder2<U>>
      void testIntersectionAgreeingWildcardBound(H h) {
    @NonNull U u1 = getPairExtends(h);
    @NonNull U u2 = getPairSuper(h);
    @NonNull U u3 = getSubPairSuper(h);
  }

  static <
          U extends @Nullable Object,
          H extends NonNullUNullableStringPairIHolder2<U> & NullableUNonNullStringPairIHolder2<U>>
      void testIntersectionAgreeingWildcardBoundReversed(H h) {
    @NonNull U u1 = getPairExtends(h);
    @NonNull U u2 = getPairSuper(h);
    @NonNull U u3 = getSubPairSuper(h);
  }

  // As above, but the type argument of each component is a subtype of the wildcard's bound that is
  // of a different class.
  static <
          U extends @Nullable Object,
          H extends NullableUNonNullStringSubPairIHolder2<U> & NonNullUSubPairIHolder2<U>>
      void testIntersectionAgreeingWildcardBoundSubclass(H h) {
    @NonNull U u = getPairExtends(h);
  }

  interface NullablePairIHolder2Copy<U extends @Nullable Object>
      extends IHolder2<Pair<@Nullable U, @Nullable String>, @NonNull String> {}

  static <B extends @Nullable Object> void takeTwoPairIHolder2s(
      IHolder2<Pair<B, @Nullable String>, @NonNull String> h,
      IHolder2<? extends Pair<? extends B, @Nullable String>, @NonNull String> k) {}

  // Both components of the upper bound of K give the same view of K as an IHolder2, though the two
  // occurrences of Pair<@Nullable U, @Nullable String> are different objects.  So inference need
  // not defer the constraint on K, which gives B the lower bound @Nullable U.  Inference must
  // reduce that constraint before it chooses a component of the upper bound of H, because only the
  // second component, NullablePairIHolder2<U>, is consistent with that lower bound.
  static <
          U extends @Nullable Object,
          H extends NonNullUNullableStringPairIHolder2<U> & NullablePairIHolder2<U>,
          K extends NullablePairIHolder2<U> & NullablePairIHolder2Copy<U>>
      void testTwoIntersectionsSameNestedViews(H h, K k) {
    takeTwoPairIHolder2s(h, k);
  }

  static <B extends @Nullable Object, S extends IHolder2<B, @Nullable String>, R extends Holder<B>>
      void iHolder2AndHolder(S s, R r) {}

  // The formal parameter types are inference variables, so the constraint H <: IHolder2<B,
  // @Nullable String> arises when inference incorporates the bounds of S, and the constraint that
  // makes B @Nullable U arises when inference incorporates the bounds of R.  Both components of the
  // upper bound of H agree with the type argument @Nullable String, but only the second component,
  // NullableIHolder2<U>, makes B @Nullable U.
  static <U extends @Nullable Object, H extends NonNullNullableIHolder2<U> & NullableIHolder2<U>>
      void testIntersectionBoundedFormals(H h, Holder<@Nullable U> nullableHolder) {
    iHolder2AndHolder(h, nullableHolder);
  }

  // As above, but only the first component, NullableNonNullIHolder2<U>, makes B @Nullable U, and
  // only the second component agrees with the type argument @Nullable String.
  static <
          U extends @Nullable Object,
          H extends NullableNonNullIHolder2<U> & NonNullNullableIHolder2<U>>
      void testIntersectionBoundedFormalsInconsistent(H h, Holder<@Nullable U> nullableHolder) {
    iHolder2AndHolder(h, nullableHolder);
  }

  static <B extends @Nullable Object, C extends B> void takeSubtypeBox(
      Box<C> b, IHolder2<B, @Nullable String> h) {}

  static <B extends @Nullable Object, C extends B> void takeSubtypeBoxLast(
      IHolder2<B, @Nullable String> h, Box<C> b) {}

  // The argument `nullableU` makes C @Nullable U.  B has the lower bound @Nullable U only because C
  // is a subtype of B, so inference must incorporate the bounds of C before it chooses a component
  // of the upper bound of H.  Only the first component, NullableNonNullIHolder2<U>, makes B
  // @Nullable U, and only the second component agrees with the type argument @Nullable String.
  static <
          U extends @Nullable Object,
          H extends NullableNonNullIHolder2<U> & NonNullNullableIHolder2<U>>
      void testIntersectionBoundFromOtherVariable(Box<@Nullable U> nullableU, H h) {
    takeSubtypeBox(nullableU, h);
    takeSubtypeBoxLast(h, nullableU);
  }

  static <
          U extends @Nullable Object,
          H extends NonNullNullableIHolder2<U> & NullableNonNullIHolder2<U>>
      void testIntersectionBoundFromOtherVariableReversed(Box<@Nullable U> nullableU, H h) {
    takeSubtypeBox(nullableU, h);
    takeSubtypeBoxLast(h, nullableU);
  }

  static <B extends @Nullable Object> Box<B> idBox(Box<B> b) {
    return b;
  }

  // As testIntersectionLaterConstraint, but the call of `boxOf` is nested more deeply.
  static <U extends @Nullable Object, H extends NonNullNullableIHolder2<U> & NullableIHolder2<U>>
      void testIntersectionLaterConstraintNested(Box<@Nullable U> nullableU, boolean b, H h) {
    takeBoxes(nullableU, idBox(idBox(boxOf(h))));
    takeBoxes(idBox(boxOf(h)), nullableU);
    takeBoxes(nullableU, b ? boxOf(h) : boxOf(h));
  }

  interface Function<P extends @Nullable Object, R extends @Nullable Object> {
    R apply(P p);
  }

  static <B extends @Nullable Object, R extends @Nullable Object> R applyTo(
      IHolder2<B, @Nullable String> h, Function<B, R> f) {
    throw new Error();
  }

  // The type of the lambda's parameter is B, whose only bound comes from the constraint H <:
  // IHolder2<B, @Nullable String>.  So inference must reduce that constraint before it resolves B,
  // which it does before it examines the body of the lambda.
  static <U extends Number, H extends NonNullNullableIHolder2<U> & NullableIHolder2<U>>
      void testIntersectionLambdaParameter(H h) {
    int i = applyTo(h, x -> x.intValue());
    String s = applyTo(h, String::valueOf);
  }

  // Every component of the upper bound of H makes B @Nullable U, so no choice of a component makes
  // these calls legal.
  static <U extends @Nullable Object, H extends NullableIHolder2<U> & NullableNonNullIHolder2<U>>
      void testIntersectionLaterConstraintError(
          Box<@NonNull U> nonNullU, Holder<@NonNull U> nonNullHolder, H h) {
    // :: error: [argument]
    takeBoxes(nonNullU, boxOf(h));
    // :: error: [type.arguments.not.inferred]
    iHolder2AndHolder(h, nonNullHolder);
  }

  // Every component of the upper bound of H makes B @NonNull U.
  static <U extends @Nullable Object, H extends NonNullNullableIHolder2<U> & NonNullIHolder2<U>>
      void testIntersectionLambdaError(@Nullable U nble, H h) {
    // :: error: [type.arguments.not.inferred]
    takeSupplier(h, s -> nble);
  }

  interface NullableUNonNullUIHolder2<U extends @Nullable Object>
      extends IHolder2<@Nullable U, @NonNull U> {}

  interface NonNullUNullableUIHolder2<U extends @Nullable Object>
      extends IHolder2<@NonNull U, @Nullable U> {}

  interface NonNullUNonNullUIHolder2<U extends @Nullable Object>
      extends IHolder2<@NonNull U, @NonNull U> {}

  static <B extends @Nullable Object> B getSame(IHolder2<B, B> h) {
    throw new Error();
  }

  static <B extends @Nullable Object> void takeSameExtends(IHolder2<B, ? extends B> h) {}

  static <B extends @Nullable Object> void takeSameSuper(IHolder2<B, ? super B> h) {}

  static <B extends @Nullable Object> void takeExtendsSuper(IHolder2<? extends B, ? super B> h) {}

  // The type IHolder2<B, B> uses B twice.  The first component of the upper bound of H would make B
  // equal to both @Nullable U and @NonNull U, so inference views H through the second component,
  // which makes B @NonNull U.
  static <
          U extends @Nullable Object,
          H extends NullableUNonNullUIHolder2<U> & NonNullUNonNullUIHolder2<U>>
      void testIntersectionRepeatedVariable(H h) {
    @NonNull U u = getSame(h);
  }

  static <
          U extends @Nullable Object,
          H extends NonNullUNullableUIHolder2<U> & NonNullUNonNullUIHolder2<U>>
      void testIntersectionRepeatedVariableSecondArgument(H h) {
    @NonNull U u = getSame(h);
  }

  // The first component would make B @NonNull U, with the lower bound @Nullable U.
  static <
          U extends @Nullable Object,
          H extends NonNullUNullableUIHolder2<U> & NonNullUNonNullUIHolder2<U>>
      void testIntersectionRepeatedVariableExtendsWildcard(H h) {
    takeSameExtends(h);
  }

  // The first component would give B the upper bound @NonNull U, and make B equal to @Nullable U or
  // give B the lower bound @Nullable U.
  static <
          U extends @Nullable Object,
          H extends NullableUNonNullUIHolder2<U> & NonNullUNonNullUIHolder2<U>>
      void testIntersectionRepeatedVariableSuperWildcard(H h) {
    takeSameSuper(h);
    takeExtendsSuper(h);
  }

  interface NullableUPairNonNullUIHolder2<U extends @Nullable Object>
      extends IHolder2<Pair<@Nullable U, @NonNull String>, @NonNull U> {}

  interface NonNullUPairNonNullUIHolder2<U extends @Nullable Object>
      extends IHolder2<Pair<@NonNull U, @NonNull String>, @NonNull U> {}

  static <B extends @Nullable Object> void takePairSuper(
      IHolder2<Pair<B, @NonNull String>, ? super B> h) {}

  // One use of B is nested in Pair, and another is not.
  static <
          U extends @Nullable Object,
          H extends NullableUPairNonNullUIHolder2<U> & NonNullUPairNonNullUIHolder2<U>>
      void testIntersectionRepeatedVariableNested(H h) {
    takePairSuper(h);
  }

  // Each component makes B @Nullable U in some position, so no view makes B @NonNull U.
  static <
          U extends @Nullable Object,
          H extends NullableUNonNullUIHolder2<U> & NonNullUNullableUIHolder2<U>>
      void testIntersectionRepeatedVariableError(H h) {
    // :: error: [type.arguments.not.inferred]
    @NonNull U u = getSame(h);
  }

  interface NullableUExtendsHolderIHolder2<U extends @Nullable Object>
      extends IHolder2<Holder<? extends @Nullable U>, @NonNull U> {}

  interface NonNullUExtendsHolderIHolder2<U extends @Nullable Object>
      extends IHolder2<Holder<? extends @NonNull U>, @NonNull U> {}

  interface NullableUSuperHolderIHolder2<U extends @Nullable Object>
      extends IHolder2<Holder<? super @Nullable U>, @NonNull U> {}

  interface NonNullUSuperHolderIHolder2<U extends @Nullable Object>
      extends IHolder2<Holder<? super @NonNull U>, @NonNull U> {}

  static <B extends @Nullable Object> void takeNestedExtends(IHolder2<Holder<? extends B>, B> h) {}

  static <B extends @Nullable Object> void takeNestedSuper(IHolder2<Holder<? super B>, B> h) {}

  static <B extends @Nullable Object> void takeExtendsNestedExtends(
      IHolder2<? extends Holder<? extends B>, B> h) {}

  // One use of B is the bound of a wildcard that is nested in Holder, and another is not nested.
  // The first component of the upper bound of H would give B conflicting bounds that involve both
  // @Nullable U and @NonNull U, so inference views H through the second component.
  static <
          U extends @Nullable Object,
          H extends NullableUExtendsHolderIHolder2<U> & NonNullUExtendsHolderIHolder2<U>>
      void testIntersectionNestedExtendsWildcard(H h) {
    takeNestedExtends(h);
    takeExtendsNestedExtends(h);
  }

  static <
          U extends @Nullable Object,
          H extends NullableUSuperHolderIHolder2<U> & NonNullUSuperHolderIHolder2<U>>
      void testIntersectionNestedSuperWildcard(H h) {
    takeNestedSuper(h);
  }

  interface NullableUNonNullUHolders<U extends @Nullable Object>
      extends IHolder2<Holder<@Nullable U>, Holder<@NonNull U>> {}

  interface NonNullUNullableUHolders<U extends @Nullable Object>
      extends IHolder2<Holder<@NonNull U>, Holder<@Nullable U>> {}

  interface NonNullUNonNullUHolders<U extends @Nullable Object>
      extends IHolder2<Holder<@NonNull U>, Holder<@NonNull U>> {}

  // The type arguments of this interface differ only in their primary annotations.
  interface NullableHolderNonNullHolder<U extends @Nullable Object>
      extends IHolder2<@Nullable Holder<@NonNull U>, @NonNull Holder<@NonNull U>> {}

  interface NullableUSubPairNonNullUPair<U extends @Nullable Object>
      extends IHolder2<SubPair<@Nullable U, String>, Pair<@NonNull U, String>> {}

  interface NonNullUSubPairNonNullUPair<U extends @Nullable Object>
      extends IHolder2<SubPair<@NonNull U, String>, Pair<@NonNull U, String>> {}

  static <B extends @Nullable Object> void takeSuperSuper(IHolder2<? super B, ? super B> h) {}

  static <B extends @Nullable Object> void takeSuperAndSuper(
      IHolder<? super B> i, IHolder2<? super B, ?> h) {}

  // The first component of the upper bound of H would give B the upper bounds Holder<@Nullable U>
  // and Holder<@NonNull U>.  Those conflict, because two parameterizations of a class that are
  // supertypes of one type have the same type arguments.  So inference views H through the second
  // component.
  static <
          U extends @Nullable Object,
          H extends NullableUNonNullUHolders<U> & NonNullUNonNullUHolders<U>>
      void testIntersectionParameterizedUpperBounds(H h) {
    takeSuperSuper(h);
  }

  // Two upper bounds whose primary annotations differ do not conflict.
  static <
          U extends @Nullable Object,
          H extends NullableUNonNullUHolders<U> & NullableHolderNonNullHolder<U>>
      void testIntersectionParameterizedUpperBoundsPrimaryAnnotations(H h) {
    takeSuperSuper(h);
  }

  // The two upper bounds are of different classes.
  static <
          U extends @Nullable Object,
          H extends NullableUSubPairNonNullUPair<U> & NonNullUSubPairNonNullUPair<U>>
      void testIntersectionParameterizedUpperBoundsSubclass(H h) {
    takeSuperSuper(h);
  }

  // The first argument, rather than another part of the view, gives B the upper bound
  // Holder<@NonNull U>, which conflicts with the upper bound from the first component.
  static <
          U extends @Nullable Object,
          H extends NullableUNonNullUHolders<U> & NonNullUNonNullUHolders<U>>
      void testIntersectionParameterizedUpperBoundOfVariable(IHolder<Holder<@NonNull U>> i, H h) {
    takeSuperAndSuper(i, h);
  }

  // Each component gives B conflicting upper bounds.
  static <
          U extends @Nullable Object,
          H extends NullableUNonNullUHolders<U> & NonNullUNullableUHolders<U>>
      void testIntersectionParameterizedUpperBoundsError(H h) {
    // :: error: [type.arguments.not.inferred]
    takeSuperSuper(h);
  }

  static class Outer<O extends @Nullable Object> {
    class Inner {}

    class GenericInner<I extends @Nullable Object> {}
  }

  interface NullableUOuterIHolder2<U extends @Nullable Object>
      extends IHolder2<Outer<@Nullable U>.Inner, @NonNull U> {}

  interface NonNullUOuterIHolder2<U extends @Nullable Object>
      extends IHolder2<Outer<@NonNull U>.Inner, @NonNull U> {}

  interface NullableUOuterGenericIHolder2<U extends @Nullable Object>
      extends IHolder2<Outer<@Nullable U>.GenericInner<@NonNull U>, @NonNull String> {}

  interface NonNullUOuterGenericIHolder2<U extends @Nullable Object>
      extends IHolder2<Outer<@NonNull U>.GenericInner<@NonNull U>, @NonNull String> {}

  static <B extends @Nullable Object> void takeOuter(IHolder2<Outer<B>.Inner, B> h) {}

  static <B extends @Nullable Object> void takeExtendsOuter(
      IHolder2<? extends Outer<B>.Inner, B> h) {}

  static <B extends @Nullable Object> void takeOuterGeneric(
      IHolder2<Outer<B>.GenericInner<B>, @NonNull String> h) {}

  static <B extends @Nullable Object> void takeOuterFirst(
      IHolder2<Outer<B>.Inner, ?> h, Box<B> b) {}

  // One use of B is a type argument of an enclosing type.  The first component of the upper bound
  // of H would make B equal to both @Nullable U and @NonNull U, so inference views H through the
  // second component.
  static <
          U extends @Nullable Object,
          H extends NullableUOuterIHolder2<U> & NonNullUOuterIHolder2<U>>
      void testIntersectionEnclosingType(H h) {
    takeOuter(h);
    takeExtendsOuter(h);
  }

  static <
          U extends @Nullable Object,
          H extends NullableUOuterGenericIHolder2<U> & NonNullUOuterGenericIHolder2<U>>
      void testIntersectionEnclosingTypeOfGeneric(H h) {
    takeOuterGeneric(h);
  }

  // At the type argument that contains B, the components differ only in the enclosing type.  The
  // second argument makes B @NonNull U, so inference must defer its choice of a component.
  static <
          U extends @Nullable Object,
          H extends NullableUOuterIHolder2<U> & NonNullUOuterIHolder2<U>>
      void testIntersectionEnclosingTypeFirst(H h, Box<@NonNull U> nonNullU) {
    takeOuterFirst(h, nonNullU);
  }
}
