import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// Inference reduces a constraint such as H <: IHolder2<@NonNull B, B>, where the upper bound of H
// is an intersection type, by viewing H as an IHolder2 through one bound of the intersection.
// These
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

  interface NullableNullable extends IHolder2<@Nullable String, @Nullable String> {}

  interface NonNullNonNull extends IHolder2<@NonNull String, @NonNull String> {}

  interface NonNullNullable extends IHolder2<@NonNull String, @Nullable String> {}

  interface NullableNonNull extends IHolder2<@Nullable String, @NonNull String> {}

  interface NullableArrayNullable extends IHolder2<@Nullable String[], @Nullable String> {}

  interface NonNullArrayNonNull extends IHolder2<@NonNull String[], @NonNull String> {}

  static <B extends @Nullable Object, C extends @Nullable Object> C getSecond(
      IHolder2<@NonNull B, C> h) {
    throw new Error();
  }

  static <B extends @Nullable Object, C extends @Nullable Object> C getSecondExtends(
      IHolder2<? extends @NonNull B, C> h) {
    throw new Error();
  }

  static <B extends @Nullable Object, C extends @Nullable Object> C getSecondSuper(
      IHolder2<? super @Nullable B, C> h) {
    throw new Error();
  }

  static <B extends @Nullable Object, C extends @Nullable Object> C getSecondExtendsArray(
      IHolder2<? extends @NonNull B[], C> h) {
    throw new Error();
  }

  // The primary annotation of a use of B gives B no bound, but it is fixed, so only one bound of H
  // agrees with it.  Inference views H through that bound, which makes C @NonNull String.
  static <H extends NullableNullable & NonNullNonNull> void testFixedPrimaryOfUse(H h) {
    getSecond(h).toString();
    getSecondExtends(h).toString();
  }

  static <H extends NonNullNonNull & NullableNullable> void testFixedPrimaryOfUseReversed(H h) {
    getSecond(h).toString();
    getSecondExtends(h).toString();
  }

  static <H extends NonNullNullable & NullableNonNull> void testFixedPrimaryOfUseSuper(H h) {
    getSecondSuper(h).toString();
  }

  static <H extends NullableArrayNullable & NonNullArrayNonNull> void testFixedPrimaryOfUseArray(
      H h) {
    getSecondExtendsArray(h).toString();
  }

  interface ExtendsNullableArrayNonNull<U extends @Nullable Object>
      extends IHolder2<IHolder<? extends @Nullable U[]>, @NonNull U> {}

  interface ExtendsNonNullArrayNonNull<U extends @Nullable Object>
      extends IHolder2<IHolder<? extends @NonNull U[]>, @NonNull U> {}

  interface SuperNonNullArrayNullable<U extends @Nullable Object>
      extends IHolder2<IHolder<? super @NonNull U[]>, @Nullable U> {}

  interface SuperNullableArrayNullable<U extends @Nullable Object>
      extends IHolder2<IHolder<? super @Nullable U[]>, @Nullable U> {}

  static <B extends @Nullable Object> void takeExtendsArray(
      IHolder2<? extends IHolder<? extends B[]>, B> h) {}

  static <B extends @Nullable Object> void takeSuperArray(
      IHolder2<? extends IHolder<? super B[]>, B> h) {}

  // Beneath the outer wildcard, inference captures the view's type argument, so it compares B[]
  // with a captured type variable whose upper bound is an array type.  The first bound of H would
  // make B @NonNull U, with the lower bound @Nullable U.
  static <
          U extends @Nullable Object,
          H extends ExtendsNullableArrayNonNull<U> & ExtendsNonNullArrayNonNull<U>>
      void testCapturedArrayUpperBound(H h) {
    takeExtendsArray(h);
  }

  // The captured type variable has a lower bound that is an array type.  The first bound of H would
  // make B @Nullable U, with the upper bound @NonNull U.
  static <
          U extends @Nullable Object,
          H extends SuperNonNullArrayNullable<U> & SuperNullableArrayNullable<U>>
      void testCapturedArrayLowerBound(H h) {
    takeSuperArray(h);
  }

  static class Outer<O extends @Nullable Object> {
    class Inner<I extends @Nullable Object> {}

    class PlainInner {}
  }

  // In this interface and in SubInnerHolder and PairOuterHolder below, a type parameter supplies
  // the
  // type argument of the enclosing type.  So these tests do not depend on whether the Checker
  // Framework keeps a qualifier that is written directly in an enclosing type, as in
  // Outer<@Nullable String>.Inner<U>; see
  // https://github.com/typetools/checker-framework/issues/8170 .
  interface InnerHolder<O extends @Nullable Object, I extends @Nullable Object>
      extends IHolder<Outer<O>.Inner<I>> {}

  interface NullableOuter<U extends @Nullable Object>
      extends InnerHolder<@Nullable String, @Nullable U> {}

  interface NonNullOuter<U extends @Nullable Object>
      extends InnerHolder<@NonNull String, @NonNull U> {}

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

  interface NullableInnerNonNull<U extends @Nullable Object>
      extends IHolder2<Outer<@NonNull String>.Inner<@Nullable U>, @NonNull String> {}

  interface NonNullInnerNullable<U extends @Nullable Object>
      extends IHolder2<Outer<@NonNull String>.Inner<@NonNull U>, @Nullable String> {}

  static <B extends @Nullable Object> B getInnerExtends(
      IHolder2<? extends Outer<? extends @Nullable Object>.Inner<B>, @Nullable String> h) {
    throw new Error();
  }

  // Beneath "? extends", the enclosing type of the view's type argument need only be a subtype of
  // the fixed enclosing type Outer<? extends @Nullable Object>.  Both bounds satisfy that, but only
  // NonNullInnerNullable<U> agrees with the fixed type argument @Nullable String.
  static <U extends @Nullable Object, H extends NullableInnerNonNull<U> & NonNullInnerNullable<U>>
      void testEnclosingTypeExtends(H h) {
    getInnerExtends(h).toString();
  }

  static <U extends @Nullable Object, H extends NonNullInnerNullable<U> & NullableInnerNonNull<U>>
      void testEnclosingTypeExtendsReversed(H h) {
    getInnerExtends(h).toString();
  }

  static class SubInnerOuter<O extends @Nullable Object> extends Outer<O> {
    class SubInner<I extends @Nullable Object> extends Inner<I> {}
  }

  interface SubInnerHolder<O extends @Nullable Object, I extends @Nullable Object>
      extends IHolder<SubInnerOuter<O>.SubInner<I>> {}

  interface NullableSubInner<U extends @Nullable Object>
      extends SubInnerHolder<@Nullable String, @Nullable U> {}

  interface NonNullSubInner<U extends @Nullable Object>
      extends SubInnerHolder<@NonNull String, @NonNull U> {}

  static <B extends @Nullable Object> B getSubInnerExtends(
      IHolder<? extends Outer<? extends @NonNull Object>.Inner<B>> h) {
    throw new Error();
  }

  // The type argument of each bound is a subclass of Outer.Inner, so its enclosing type corresponds
  // to that of the wildcard's bound only when it is viewed as an Outer.Inner.
  static <U extends @Nullable Object, H extends NullableSubInner<U> & NonNullSubInner<U>>
      void testEnclosingTypeExtendsSubclass(H h) {
    getSubInnerExtends(h).toString();
  }

  interface NullableWildcardOuter<U extends @Nullable Object>
      extends IHolder2<Outer<? extends @Nullable Object>.Inner<@Nullable U>, @NonNull String> {}

  interface NonNullWildcardOuter<U extends @Nullable Object>
      extends IHolder2<Outer<? extends @Nullable Object>.Inner<@NonNull U>, @Nullable String> {}

  static <B extends @Nullable Object> B getInnerSuper(
      IHolder2<? super Outer<@NonNull String>.Inner<B>, @Nullable String> h) {
    throw new Error();
  }

  // Beneath "? super", the fixed enclosing type Outer<@NonNull String> need only be a subtype of
  // the enclosing type of the view's type argument.
  static <U extends @Nullable Object, H extends NullableWildcardOuter<U> & NonNullWildcardOuter<U>>
      void testEnclosingTypeSuper(H h) {
    getInnerSuper(h).toString();
  }

  interface Pair<P1 extends @Nullable Object, P2 extends @Nullable Object> {}

  interface PairOuterHolder<P1 extends @Nullable Object, P2 extends @Nullable Object>
      extends IHolder<Outer<Pair<P1, P2>>.PlainInner> {}

  interface NullablePairOuter<U extends @Nullable Object>
      extends PairOuterHolder<@Nullable U, @Nullable String> {}

  interface NonNullPairOuter<U extends @Nullable Object>
      extends PairOuterHolder<@NonNull U, @NonNull String> {}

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

  static <B extends @Nullable Object> void takePlainInner(
      IHolder<Outer<B>.PlainInner> h, Box<B> b) {}

  // Both bounds of H extend OuterHolder<O>, with different annotations on O.  Within OuterHolder,
  // viewing them as an IHolder substitutes O for itself, so javac can use the same type object for
  // the type argument Outer<O>.PlainInner of both views.  Those type arguments differ only in the
  // annotations in their enclosing types.  The second argument determines B, so inference must
  // defer its choice of a bound.
  interface OuterHolder<O extends @Nullable Object> extends IHolder<Outer<O>.PlainInner> {
    default <H extends NullableOuterHolder<O> & NonNullOuterHolder<O>> void testSharedJavaType(
        H h, Box<@NonNull O> b) {
      takePlainInner(h, b);
    }

    default <H extends NonNullOuterHolder<O> & NullableOuterHolder<O>>
        void testSharedJavaTypeReversed(H h, Box<@Nullable O> b) {
      takePlainInner(h, b);
    }
  }

  interface NullableOuterHolder<U extends @Nullable Object> extends OuterHolder<@Nullable U> {}

  interface NonNullOuterHolder<U extends @Nullable Object> extends OuterHolder<@NonNull U> {}
}
