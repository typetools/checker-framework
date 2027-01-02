import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// The least upper bound of a type with an ignored position and a type with real annotations at that
// position.  B = U comes from a use with an explicit annotation, so it ignores annotations, and the
// component type of arrOf's result is an ignored position.  In the least upper bound with @Nullable
// U[], the component type is @Nullable U, which is not an ignored position.
public class LubOfIgnoredPosition {
  static class Box<T> {}

  static <B extends @Nullable Object> B[] arrOf(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <B extends @Nullable Object> List<? extends B> listOf(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <B extends @Nullable Object> B[] arrOfN(Box<@Nullable B> b, B other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S pick2(S a, S b) {
    return a;
  }

  static <S extends @Nullable Object> S pick3(S a, S b, S c) {
    return a;
  }

  static <U extends @Nullable Object> void test(
      Box<@NonNull U> nonNullU,
      @NonNull U nn,
      @Nullable U nble,
      @Nullable U[] nullableArr,
      @NonNull U[] nonNullArr,
      List<? extends @Nullable U> nullableList) {
    // :: error: (dereference.of.nullable)
    pick2(arrOf(nonNullU, nn), nullableArr)[0].toString();
    // :: error: (dereference.of.nullable)
    pick2(nullableArr, arrOf(nonNullU, nn))[0].toString();
    @Nullable U[] r1 = pick2(arrOf(nonNullU, nn), nullableArr);
    // :: error: (dereference.of.nullable)
    r1[0].toString();
    @Nullable U[] r2 = pick2(nullableArr, arrOf(nonNullU, nn));
    // :: error: (dereference.of.nullable)
    r2[0].toString();
    pick2(arrOf(nonNullU, nn), nonNullArr)[0].toString();

    // :: error: (dereference.of.nullable)
    pick2(listOf(nonNullU, nn), nullableList).get(0).toString();
    // :: error: (dereference.of.nullable)
    pick2(nullableList, listOf(nonNullU, nn)).get(0).toString();

    // Both inputs have an ignored position at the component type.
    pick2(arrOf(nonNullU, nn), arrOf(nonNullU, nn))[0].toString();
    // :: error: (dereference.of.nullable)
    pick2(arrOf(nonNullU, nn), arrOf(nonNullU, nble))[0].toString();
    // :: error: (dereference.of.nullable)
    pick2(arrOf(nonNullU, nble), arrOf(nonNullU, nn))[0].toString();
  }

  static class Parent<T extends @Nullable Object> {
    T get() {
      throw new RuntimeException();
    }
  }

  static class Child<T extends @Nullable Object> extends Parent<T> {}

  static <B extends @Nullable Object> Child<B>[] childArrOfN(Box<@Nullable B> b, B other) {
    throw new RuntimeException();
  }

  static <B extends @Nullable Object> Child<? extends B>[] wildcardChildArrOfN(
      Box<@Nullable B> b, B other) {
    throw new RuntimeException();
  }

  // The component types of the arrays are of different classes, so the type argument of Child, an
  // ignored position, corresponds to that of Parent only when Child is viewed as Parent.  The
  // ignored position has the annotation @Nullable, and the real one is @NonNull.
  static <U extends @Nullable Object> void testArrayComponentSupertype(
      Box<@Nullable U> nullableU,
      @NonNull U nn,
      Parent<@NonNull U>[] nonNullParentArr,
      Parent<? extends @NonNull U>[] wildcardNonNullParentArr) {
    Parent<@NonNull U>[] r1 = pick2(childArrOfN(nullableU, nn), nonNullParentArr);
    Parent<@NonNull U>[] r2 = pick2(nonNullParentArr, childArrOfN(nullableU, nn));
    pick2(wildcardChildArrOfN(nullableU, nn), wildcardNonNullParentArr)[0].get().toString();
    pick2(wildcardNonNullParentArr, wildcardChildArrOfN(nullableU, nn))[0].get().toString();
  }

  static <B extends @Nullable Object> Parent<B>[] parentArrOfN(Box<@Nullable B> b, B other) {
    throw new RuntimeException();
  }

  // As in testArrayComponentSupertype, but the input with the ignored position is the one whose
  // component type is the supertype.  The real annotation @NonNull of the Child type argument must
  // be kept in the least upper bound, rather than being treated as ignored.
  static <U extends @Nullable Object> void testArrayComponentSubtypeHasRealAnnotation(
      Box<@Nullable U> nullableU,
      @NonNull U nn,
      Child<@NonNull U>[] nonNullChildArr,
      Parent<@NonNull U>[] nonNullParentArr) {
    pick2(parentArrOfN(nullableU, nn), nonNullChildArr)[0].get().toString();
    pick2(nonNullChildArr, parentArrOfN(nullableU, nn))[0].get().toString();
    pick3(parentArrOfN(nullableU, nn), nonNullChildArr, nonNullParentArr)[0].get().toString();
    pick3(nonNullChildArr, parentArrOfN(nullableU, nn), nonNullParentArr)[0].get().toString();
    Parent<@NonNull U>[] r1 = pick2(parentArrOfN(nullableU, nn), nonNullChildArr);
    Parent<@NonNull U>[] r2 = pick2(nonNullChildArr, parentArrOfN(nullableU, nn));
  }

  // The least upper bound of three types does not depend on their order.
  static <U extends @Nullable Object> void testOrder(
      Box<@Nullable U> nullableU,
      Box<@NonNull U> nonNullU,
      @NonNull U nn,
      @NonNull U[] nonNullArr,
      @Nullable U[] nullableArr) {
    // The ignored positions have the annotation @Nullable, and the real one is @NonNull.
    pick3(arrOfN(nullableU, nn), arrOfN(nullableU, nn), nonNullArr)[0].toString();
    pick3(arrOfN(nullableU, nn), nonNullArr, arrOfN(nullableU, nn))[0].toString();
    pick3(nonNullArr, arrOfN(nullableU, nn), arrOfN(nullableU, nn))[0].toString();

    // The ignored positions have the annotation @NonNull, and the real one is
    // @Nullable.
    // :: error: (dereference.of.nullable)
    pick3(arrOf(nonNullU, nn), arrOf(nonNullU, nn), nullableArr)[0].toString();
    // :: error: (dereference.of.nullable)
    pick3(arrOf(nonNullU, nn), nullableArr, arrOf(nonNullU, nn))[0].toString();
    // :: error: (dereference.of.nullable)
    pick3(nullableArr, arrOf(nonNullU, nn), arrOf(nonNullU, nn))[0].toString();
  }

  static <B extends @Nullable Object> ArrayList<B>[] arrayListArrOfN(Box<@Nullable B> b, B other) {
    throw new RuntimeException();
  }

  // The least upper bound of arrays of different classes, whose component types are viewed as the
  // class of the result's component type.
  static <U extends @Nullable Object> void testArraysOfDifferentClasses(
      Box<@Nullable U> nullableU, @NonNull U nn, List<@NonNull U>[] nonNullArr) {
    // The ignored position has the annotation @Nullable, and the real one is @NonNull.
    pick2(arrayListArrOfN(nullableU, nn), nonNullArr)[0].get(0).toString();
    pick2(nonNullArr, arrayListArrOfN(nullableU, nn))[0].get(0).toString();
  }
}
