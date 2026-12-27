// A's instantiation ignores annotations, because its EQUAL bound comes from a use with an explicit
// annotation; it gets its annotations from `other`.  The ignored position, the type argument of a
// subclass, corresponds to a position in the bound of a wildcard of a different class: an upper
// bound of a superclass, or a lower bound of a subclass.  The position can also be the type
// argument of an enclosing type of the subclass type, and the lower bound's declaration of its
// supertype can fix the corresponding type argument.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.Covariant;

public class WildcardBoundOfIgnoredPosition {
  static class Box<T extends @Nullable Object> {}

  static class ExtendsParent<X extends @Nullable Object> {}

  static class ExtendsWrap<A extends @Nullable Object> extends ExtendsParent<ArrayList<A>> {}

  static class SuperParent<X extends @Nullable Object> {}

  static class SuperWrap<A extends @Nullable Object> extends SuperParent<List<A>> {}

  static <A extends @Nullable Object> List<ExtendsWrap<A>> mkExtends(Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  static <A extends @Nullable Object> List<SuperWrap<A>> mkSuper(Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  // The declaration of the lower bound's supertype fixes its type argument.
  static class NonNullStrings extends ArrayList<@NonNull String> {}

  // The type argument of the superclass is a type parameter of an enclosing class.
  static class Outer<A extends @Nullable Object> {
    class Inner extends ExtendsParent<A> {}
  }

  static <A extends @Nullable Object> List<Outer<A>.Inner> mkInner(Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  // Each wildcard bound constrains the ignored position in one direction only.
  static class Two<X extends @Nullable Object, Y extends @Nullable Object> {}

  static class TwoWrap<A extends @Nullable Object>
      extends Two<List<? extends A>, List<? extends A>> {}

  static <A extends @Nullable Object> List<TwoWrap<A>> mkTwo(Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  // Each wildcard bound is a lower bound nested in a lower bound, which reverses the comparison
  // twice, so each constrains the ignored position from above.
  static class TwoSuperWrap<A extends @Nullable Object>
      extends Two<List<? super List<? super A>>, List<? super List<? super A>>> {}

  static <A extends @Nullable Object> List<TwoSuperWrap<A>> mkTwoSuper(
      Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  // As TwoSuperWrap, but the inner lower bound is of a subclass of the class in the declaration of
  // the supertype, so its type argument is found through the subclass's declaration of its
  // supertype.  That type argument is itself a wildcard, whose containment keeps the direction.
  static class Base<E extends @Nullable Object> {}

  static class Derived<E extends @Nullable Object> extends Base<E> {}

  static class TwoSuperBaseWrap<A extends @Nullable Object>
      extends Two<List<? super Base<? super A>>, List<? super Base<? super A>>> {}

  static <A extends @Nullable Object> List<TwoSuperBaseWrap<A>> mkTwoSuperBase(
      Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  // As TwoSuperWrap, but the type arguments of Two are arrays.  Array components are covariant, so
  // the comparison of the components keeps the direction of the nested lower bounds.
  static class TwoSuperArrayWrap<A extends @Nullable Object>
      extends Two<List<? super List<? super A>>[], List<? super List<? super A>>[]> {}

  static <A extends @Nullable Object> List<TwoSuperArrayWrap<A>> mkTwoSuperArray(
      Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  // Both type arguments of a covariant class use the same type parameter.
  @Covariant({0, 1})
  static class CovariantPair<X extends @Nullable Object, Y extends @Nullable Object> {}

  static class Repeat<A extends @Nullable Object> extends CovariantPair<A, A> {}

  static <A extends @Nullable Object> List<Repeat<A>> mkRepeat(Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  // The wildcard bounds are arrays.  Array components are covariant, so each wildcard bound still
  // constrains the ignored position in one direction only.
  static class ArrayTwoWrap<A extends @Nullable Object> extends Two<A[], A[]> {}

  static <A extends @Nullable Object> List<ArrayTwoWrap<A>> mkArrayTwo(
      Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  // The bound of a wildcard in the declaration of the supertype is of a subclass of the class of
  // the corresponding wildcard's bound.
  static class NestedWrap<A extends @Nullable Object>
      extends ExtendsParent<List<? extends ArrayList<A>>> {}

  static <A extends @Nullable Object> List<NestedWrap<A>> mkNested(Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  // The declaration of the supertype has a wildcard whose bound is the type parameter, where the
  // lower bound has a type argument that is not a wildcard.  The type hierarchy requires that type
  // argument, @Nullable U, to be contained in `? extends A`, so A must be above it.
  static class WildcardWrap<A extends @Nullable Object> extends SuperParent<List<? extends A>> {}

  static <A extends @Nullable Object> List<WildcardWrap<A>> mkWildcard(
      Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  static <A extends @Nullable Object>
      List<SuperWrap<List<? extends Two<Integer, A>>>> mkMixedExtendsWildcard(
          Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  static <A extends @Nullable Object>
      List<SuperWrap<List<? super Two<Integer, A>>>> mkMixedSuperWildcard(
          Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  // Both the declaration of the supertype and that of the lower bound's supertype use a type
  // parameter more than once, so the ignored position corresponds to the first type argument of
  // TripleDerived twice:  once in the direction of a wildcard bound, and once for equality.
  static class Triple<
      X extends @Nullable Object, Y extends @Nullable Object, Z extends @Nullable Object> {}

  static class TripleWrap<A extends @Nullable Object>
      extends SuperParent<Triple<? super A, A, ? extends A>> {}

  static class TripleDerived<P extends @Nullable Object, Q extends @Nullable Object>
      extends Triple<P, P, Q> {}

  static <A extends @Nullable Object> List<TripleWrap<A>> mkTriple(Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S id(S s) {
    return s;
  }

  static <U extends @Nullable Object> void extendsBound(
      Box<@Nullable U> nullableU, @NonNull U nn, @Nullable U nble) {
    List<? extends ExtendsParent<? extends List<@NonNull U>>> r1 = id(mkExtends(nullableU, nn));
    List<? extends ExtendsParent<? extends List<@Nullable U>>> r2 = id(mkExtends(nullableU, nble));
    // :: error: (type.arguments.not.inferred)
    List<? extends ExtendsParent<? extends List<@NonNull U>>> r3 = id(mkExtends(nullableU, nble));
  }

  static <U extends @Nullable Object> void superBound(
      Box<@Nullable U> nullableU, @NonNull U nn, @Nullable U nble) {
    List<? extends SuperParent<? super ArrayList<@NonNull U>>> r1 = id(mkSuper(nullableU, nn));
    List<? extends SuperParent<? super ArrayList<@Nullable U>>> r2 = id(mkSuper(nullableU, nble));
    // :: error: (type.arguments.not.inferred)
    List<? extends SuperParent<? super ArrayList<@NonNull U>>> r3 = id(mkSuper(nullableU, nble));
  }

  static void superBoundWithFixedArgument(Box<@Nullable String> nullableString, String nn) {
    List<? extends SuperParent<? super NonNullStrings>> r1 = id(mkSuper(nullableString, nn));
  }

  // The lower bound's declaration of its supertype has a wildcard whose bound uses the type
  // parameter in one part and fixes the annotation of another.
  static <U extends @Nullable Object> void superBoundWithFixedArgumentInWildcard(
      Box<@Nullable U> nullableU, @NonNull U nn, @Nullable U nble) {
    class ExtendsList<E extends @Nullable Object>
        extends ArrayList<List<? extends Two<E, @NonNull U>>> {}
    class SuperList<E extends @Nullable Object>
        extends ArrayList<List<? super Two<E, @NonNull U>>> {}
    List<? extends SuperParent<? super ExtendsList<Integer>>> r1 =
        id(mkMixedExtendsWildcard(nullableU, nn));
    List<? extends SuperParent<? super ExtendsList<Integer>>> r2 =
        // :: error: (type.arguments.not.inferred)
        id(mkMixedExtendsWildcard(nullableU, nble));
    List<? extends SuperParent<? super SuperList<Integer>>> r3 =
        id(mkMixedSuperWildcard(nullableU, nn));
    List<? extends SuperParent<? super SuperList<Integer>>> r4 =
        // :: error: (type.arguments.not.inferred)
        id(mkMixedSuperWildcard(nullableU, nble));
  }

  static <U extends @Nullable Object> void repeatedTypeParameters(
      Box<@Nullable U> nullableU, @Nullable U nble) {
    List<? extends SuperParent<? super TripleDerived<@Nullable U, @NonNull U>>> r1 =
        id(mkTriple(nullableU, nble));
    List<? extends SuperParent<? super TripleDerived<@NonNull U, @NonNull U>>> r2 =
        // :: error: (type.arguments.not.inferred)
        id(mkTriple(nullableU, nble));
  }

  static <U extends @Nullable Object> void enclosingTypeArgument(
      Box<@Nullable U> nullableU, @NonNull U nn) {
    List<? extends ExtendsParent<@NonNull U>> r1 = id(mkInner(nullableU, nn));
  }

  static <U extends @Nullable Object> void directionOfWildcardBounds(
      Box<@Nullable U> nullableU, @NonNull U nn) {
    List<? extends Two<? extends List<? extends @NonNull U>, ? extends List<? extends @Nullable U>>>
        r1 = id(mkTwo(nullableU, nn));
  }

  static <U extends @Nullable Object> void directionOfNestedLowerBounds(
      Box<@Nullable U> nullableU, @NonNull U nn) {
    List<
            ? extends
                Two<
                    ? extends List<? super List<? super @NonNull U>>,
                    ? extends List<? super List<? super @Nullable U>>>>
        r1 = id(mkTwoSuper(nullableU, nn));
  }

  static <U extends @Nullable Object> void directionOfNestedLowerBoundsOfSubclass(
      Box<@Nullable U> nullableU, @NonNull U nn) {
    List<
            ? extends
                Two<
                    ? extends List<? super Derived<? super @NonNull U>>,
                    ? extends List<? super Derived<? super @Nullable U>>>>
        r1 = id(mkTwoSuperBase(nullableU, nn));
  }

  static <U extends @Nullable Object> void directionOfNestedLowerBoundsInArrays(
      Box<@Nullable U> nullableU, @NonNull U nn) {
    List<
            ? extends
                Two<
                    ? extends List<? super List<? super @NonNull U>>[],
                    ? extends List<? super List<? super @Nullable U>>[]>>
        r1 = id(mkTwoSuperArray(nullableU, nn));
  }

  static <U extends @Nullable Object> void covariantArgumentsInWildcardBound(
      Box<@Nullable U> nullableU, @NonNull U nn, @Nullable U nble) {
    // TODO: This is a false positive.  Inference requires A to equal both type arguments of
    // CovariantPair, although they are covariant.  See
    // https://github.com/typetools/checker-framework/issues/7708 .
    // :: error: (argument)
    List<? extends CovariantPair<@NonNull U, @Nullable U>> r1 = id(mkRepeat(nullableU, nn));
    List<? extends CovariantPair<@NonNull U, @Nullable U>> r2 =
        // :: error: (type.arguments.not.inferred)
        id(mkRepeat(nullableU, nble));
  }

  static <U extends @Nullable Object> void directionOfArrayWildcardBounds(
      Box<@Nullable U> nullableU, @NonNull U nn) {
    List<? extends Two<? extends @NonNull U[], ? extends @Nullable U[]>> r1 =
        id(mkArrayTwo(nullableU, nn));
  }

  static <U extends @Nullable Object> void wildcardInDeclarationOfSupertype(
      Box<@Nullable U> nullableU, @NonNull U nn) {
    List<? extends SuperParent<? super List<@Nullable U>>> r1 = id(mkWildcard(nullableU, nn));
  }

  static <U extends @Nullable Object> void nestedWildcardBound(
      Box<@Nullable U> nullableU, @NonNull U nn, @Nullable U nble) {
    List<? extends ExtendsParent<? extends List<? extends List<@NonNull U>>>> r1 =
        id(mkNested(nullableU, nn));
    List<? extends ExtendsParent<? extends List<? extends List<@Nullable U>>>> r2 =
        id(mkNested(nullableU, nble));
    List<? extends ExtendsParent<? extends List<? extends List<@NonNull U>>>> r3 =
        // :: error: (type.arguments.not.inferred)
        id(mkNested(nullableU, nble));
  }
}
