// Test case for https://github.com/typetools/checker-framework/issues/3028

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import org.checkerframework.checker.initialization.qual.Initialized;
import org.checkerframework.checker.initialization.qual.UnknownInitialization;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.Covariant;

public class Issue3028 {
  void cast(Object o) {
    Issue3028 cast = (Issue3028) o;
  }

  void initializedCast(Object o) {
    Issue3028 cast = (@Initialized Issue3028) o;
  }

  void nullableCast(@Nullable Object o) {
    // :: warning: [cast.unsafe]
    Issue3028 cast = (@NonNull Issue3028) o;
  }

  void arrayCast(Object[] o) {
    Issue3028[] cast = (Issue3028[]) o;
  }

  void unsafeParameterizedDowncast(Collection<@Nullable String> c) {
    // :: warning: [cast.unsafe]
    List<@NonNull String> list = (List<@NonNull String>) c;
  }

  void safeParameterizedDowncast(Collection<@Nullable String> c) {
    List<@Nullable String> list = (List<@Nullable String>) c;
  }

  void safeParameterizedDowncastToArrayList(Collection<@NonNull String> c) {
    ArrayList<@NonNull String> list = (ArrayList<@NonNull String>) c;
  }

  void unsafeParameterizedUpcast(ArrayList<@Nullable String> c) {
    // :: warning: [cast.unsafe]
    List<@NonNull String> list = (List<@NonNull String>) c;
  }

  void nullToArray() {
    // The null value has no elements, so the qualifiers of the elements need no check.
    @Nullable String[] strings = (@Nullable String[]) null;
    @Nullable String @Nullable [][] strings2 = (@Nullable String @Nullable [][]) null;
    varargs((String[]) null);
  }

  void nullToNonNullArray() {
    // The cast still checks the primary qualifier of the array.
    // :: warning: [cast.unsafe]
    String @NonNull [] strings = (String @NonNull []) null;
  }

  void varargs(String @Nullable ... strings) {}

  void nullToParameterized() {
    // The null value has every type argument, so the type arguments need no check.
    @Nullable List<@NonNull String> list = (List<@NonNull String>) null;
  }

  void castNullToDeclarationBounds() {
    // The cast can only yield null, which has every type argument.
    Object l = (@Nullable @UnknownInitialization List<@NonNull String>) null;
  }

  void safeParameterizedUpcast(ArrayList<@NonNull String> c) {
    List<@NonNull String> list = (List<@NonNull String>) c;
  }

  void unrelatedInterfaces(Runnable r) {
    Serializable s = (Serializable) r;
  }

  void unrelatedInterfacesNullable(@Nullable Runnable r) {
    // :: warning: [cast.unsafe]
    Serializable s = (@NonNull Serializable) r;
  }

  <T extends Collection<@Nullable String>> void typeVariableDowncast(T t) {
    // :: warning: [cast.unsafe]
    List<@NonNull String> list = (List<@NonNull String>) t;
  }

  <T extends Collection<@Nullable String>> void safeTypeVariableDowncast(T t) {
    List<@Nullable String> list = (List<@Nullable String>) t;
  }

  <U extends Collection<@Nullable String>, T extends U> void nestedTypeVariableDowncast(T t) {
    // :: warning: [cast.unsafe]
    List<@NonNull String> list = (List<@NonNull String>) t;
  }

  <U extends Collection<@Nullable String>, T extends U> void safeNestedTypeVariableDowncast(T t) {
    List<@Nullable String> list = (List<@Nullable String>) t;
  }

  @SuppressWarnings("unchecked")
  <T extends Issue3028> T castToTypeVariable(Object o) {
    // The run-time check verifies Issue3028, not the subtype of Issue3028 that T stands for.
    // :: warning: [cast.unsafe]
    return (T) o;
  }

  <T extends Issue3028> T castTypeVariableToItself(T t) {
    return (T) t;
  }

  @SuppressWarnings("unchecked")
  <S, T> T castBetweenUnrelatedTypeVariables(S s) {
    // The run-time check verifies Object, not the type that T stands for.
    // :: warning: [cast.unsafe]
    return (T) s;
  }

  <T, S extends T> T upcastBetweenTypeVariables(S s) {
    return (T) s;
  }

  <T> @Nullable T castNullToTypeVariable() {
    return (@Nullable T) null;
  }

  @SuppressWarnings("unchecked")
  <T extends Runnable & Serializable> T castToTypeVariableWithIntersectionBound(Object o) {
    // The run-time check verifies Runnable and Serializable, not the type that T stands for.
    // :: warning: [cast.unsafe]
    return (T) o;
  }

  interface RunnableBox<E extends Runnable> {
    E get();
  }

  // The capture of `? extends T` has the upper bound `T & Runnable`.
  <T extends Serializable> T upcastFromCaptureWithIntersectionBound(RunnableBox<? extends T> box) {
    return (T) box.get();
  }

  void intersectionCast(Object o) {
    Object s = (Runnable & Serializable) o;
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  void rawDowncast(Collection c) {
    // An unchecked cast does not verify the type arguments.
    // :: warning: [cast.unsafe]
    List<String> list = (List<String>) c;
  }

  @SuppressWarnings("unchecked")
  void uncheckedDowncast(Object o) {
    // :: warning: [cast.unsafe]
    List<@Nullable String> list = (List<@Nullable String>) o;
  }

  @SuppressWarnings("unchecked")
  <T> void uncheckedWildcardCast(Comparator<? super T> c) {
    // :: warning: [cast.unsafe]
    Comparator<T> c2 = (Comparator<T>) c;
  }

  static class StringList extends ArrayList<@NonNull String> {}

  void downcastToNonGenericSubclass(List<@NonNull String> list) {
    StringList s = (StringList) list;
  }

  void unsafeDowncastToNonGenericSubclass(List<@Nullable String> list) {
    // :: warning: [cast.unsafe]
    StringList s = (StringList) list;
  }

  <T extends Runnable & List<@Nullable String>>
      void unsafeDowncastToNonGenericSubclassFromIntersection(T t) {
    // As in unsafeDowncastToNonGenericSubclass, the value is a List<@Nullable String>.
    // :: warning: [cast.unsafe]
    StringList s = (StringList) t;
  }

  <T extends List<@Nullable String> & Runnable>
      void unsafeDowncastToNonGenericSubclassFromIntersectionListFirst(T t) {
    // :: warning: [cast.unsafe]
    StringList s = (StringList) t;
  }

  <T extends Runnable & List<@NonNull String>> void downcastToNonGenericSubclassFromIntersection(
      T t) {
    StringList s = (StringList) t;
  }

  <T extends Runnable & List<@NonNull String>> void downcastFromIntersection(T t) {
    ArrayList<@NonNull String> list = (ArrayList<@NonNull String>) t;
  }

  <T extends Runnable & List<@Nullable String>> void unsafeDowncastFromIntersection(T t) {
    // :: warning: [cast.unsafe]
    ArrayList<@NonNull String> list = (ArrayList<@NonNull String>) t;
  }

  void upcastToObject(List<@Nullable String> list) {
    Object o = (Object) list;
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  void rawUpcast(ArrayList<String> c) {
    List list = (List) c;
  }

  @SuppressWarnings("rawtypes")
  void rawUpcastToWildcard(List rawList) {
    List<?> list = (List<?>) rawList;
    // A raw type determines no type arguments.
    // :: warning: [cast.unsafe]
    List<? extends @NonNull Object> list2 = (List<? extends @NonNull Object>) rawList;
  }

  @SuppressWarnings("rawtypes")
  void rawDowncastToWildcard(List rawList) {
    ArrayList<?> list = (ArrayList<?>) rawList;
    // :: warning: [cast.unsafe]
    ArrayList<? extends @NonNull Object> list2 = (ArrayList<? extends @NonNull Object>) rawList;
  }

  void primitiveCasts(long l, Integer i) {
    int x = (int) l;
    long y = (long) x;
    int z = (int) i;
  }

  void boxingCast(int i) {
    Comparable<Integer> c = (Comparable<Integer>) i;
    Object o = (Object) i;
  }

  void unboundedWildcardDowncast(Object o) {
    List<?> list = (List<?>) o;
    List<? extends @Nullable Object> list2 = (List<? extends @Nullable Object>) o;
  }

  void nonNullWildcardDowncast(Object o) {
    // The run-time check does not verify that the list has no null elements.
    // :: warning: [cast.unsafe]
    List<? extends @NonNull Object> list = (List<? extends @NonNull Object>) o;
  }

  static class Outer<T> {
    class Inner {}
  }

  void nonNullWildcardEnclosingTypeDowncast(Object o) {
    Outer<?>.Inner inner = (Outer<?>.Inner) o;
    // The run-time check does not verify the type argument of the enclosing type.
    // :: warning: [cast.unsafe]
    Outer<? extends @NonNull Object>.Inner inner2 = (Outer<? extends @NonNull Object>.Inner) o;
  }

  void enclosingTypeArgumentUpcast(
      Outer<@Nullable String>.Inner nullableInner, Outer<@NonNull String>.Inner nonNullInner) {
    Outer<@NonNull String>.Inner inner = (Outer<@NonNull String>.Inner) nonNullInner;
    // :: warning: [cast.unsafe]
    Outer<@NonNull String>.Inner inner2 = (Outer<@NonNull String>.Inner) nullableInner;
  }

  void enclosingTypeArgumentWildcardUpcast(
      List<Outer<@Nullable String>.Inner> nullableInners,
      List<Outer<@NonNull String>.Inner> nonNullInners,
      List<ArrayList<Outer<@Nullable String>.Inner>> nullableInnerLists) {
    List<? extends Outer<@NonNull String>.Inner> l =
        (List<? extends Outer<@NonNull String>.Inner>) nonNullInners;
    List<?> l2 = (List<?>) nullableInners;
    List<? extends Outer<@NonNull String>.Inner> l3 =
        // :: warning: [cast.unsafe]
        (List<? extends Outer<@NonNull String>.Inner>) nullableInners;
    List<? super Outer<@NonNull String>.Inner> l4 =
        // :: warning: [cast.unsafe]
        (List<? super Outer<@NonNull String>.Inner>) nullableInners;
    List<? extends Collection<Outer<@NonNull String>.Inner>> l5 =
        // :: warning: [cast.unsafe]
        (List<? extends Collection<Outer<@NonNull String>.Inner>>) nullableInnerLists;
  }

  void enclosingTypeArgumentWildcardContainment(
      List<Outer<String>.Inner> inners,
      List<Outer<@Nullable String>.Inner> nullableInners,
      List<? extends Outer<String>.Inner> wildcardInners) {
    // Outer<?> contains Outer<String>, so this is a safe widening.
    List<? extends Outer<?>.Inner> l = (List<? extends Outer<?>.Inner>) inners;
    List<? extends Outer<?>.Inner> l2 = (List<? extends Outer<?>.Inner>) nullableInners;
    List<? extends Outer<?>.Inner> l3 = (List<? extends Outer<?>.Inner>) wildcardInners;
  }

  <T extends Outer<@Nullable String>.Inner, U extends Outer<@NonNull String>.Inner>
      void enclosingTypeArgumentTypeVariableUpcast(List<T> nullableInners, List<U> nonNullInners) {
    List<? extends Outer<@NonNull String>.Inner> l =
        (List<? extends Outer<@NonNull String>.Inner>) nonNullInners;
    List<? extends Outer<@NonNull String>.Inner> l2 =
        // :: warning: [cast.unsafe]
        (List<? extends Outer<@NonNull String>.Inner>) nullableInners;
  }

  // The qualifiers of the type arguments of Class never matter.
  void enclosingTypeArgumentWithinClass(
      Class<Outer<@Nullable String>.Inner> c, List<Class<Outer<@Nullable String>.Inner>> l) {
    Object o = (Class<Outer<@NonNull String>.Inner>) c;
    Object o2 = (List<Class<Outer<@NonNull String>.Inner>>) l;
  }

  @Covariant(0)
  static class CovariantOuter<X> {
    class Inner {}
  }

  @Covariant(0)
  static class CovariantHierarchyOuter<X> {
    class Parent {}

    class Child extends Parent {}
  }

  static class InvariantHierarchyOuter<X> {
    class Parent {}

    class Child extends Parent {}
  }

  // CovariantHierarchyOuter is covariant, so a value of type
  // `CovariantHierarchyOuter<@NonNull String>.Parent` that is a Child is a
  // `CovariantHierarchyOuter<@Nullable String>.Child`.
  void covariantEnclosingTypeArgumentDowncast(
      CovariantHierarchyOuter<@NonNull String>.Parent nonNullParent,
      CovariantHierarchyOuter<@Nullable String>.Parent nullableParent,
      InvariantHierarchyOuter<@NonNull String>.Parent invariantParent) {
    Object o = (CovariantHierarchyOuter<@Nullable String>.Child) nonNullParent;
    // :: warning: [cast.unsafe]
    Object o2 = (CovariantHierarchyOuter<@NonNull String>.Child) nullableParent;
    // :: warning: [cast.unsafe]
    Object o3 = (InvariantHierarchyOuter<@Nullable String>.Child) invariantParent;
  }

  void covariantEnclosingTypeArgumentUpcast(
      View<CovariantOuter<@NonNull String>.Inner> nonNullView,
      View<CovariantOuter<@Nullable String>.Inner> nullableView) {
    Object o = (View<CovariantOuter<@Nullable String>.Inner>) nonNullView;
    // :: warning: [cast.unsafe]
    Object o2 = (View<CovariantOuter<@NonNull String>.Inner>) nullableView;
  }

  // View is covariant, so `View<CovariantOuter<@NonNull String>.Inner>` is a subtype of
  // `View<CovariantOuter<@Nullable String>.Inner>` and therefore of a View whose type argument is
  // a wildcard with any lower bound.  The lower bound is not compared with the type argument.
  void covariantEnclosingTypeArgumentUpcastToSuperWildcard(
      View<CovariantOuter<@NonNull String>.Inner> nonNullView) {
    Object o = (View<? super CovariantOuter<@Nullable String>.Inner>) nonNullView;
  }

  // ReadView and CovariantOuter are covariant, so a value of type
  // `View<CovariantOuter<@NonNull String>.Inner>` that is a ReadView is a
  // `ReadView<CovariantOuter<@Nullable String>.Inner>`.
  void covariantEnclosingTypeArgumentDowncastToCovariantClass(
      View<CovariantOuter<@NonNull String>.Inner> nonNullView,
      View<CovariantOuter<@Nullable String>.Inner> nullableView) {
    Object o = (ReadView<CovariantOuter<@Nullable String>.Inner>) nonNullView;
    // :: warning: [cast.unsafe]
    Object o2 = (ReadView<CovariantOuter<@NonNull String>.Inner>) nullableView;
    // ViewB is not covariant, and it permits passing a `CovariantOuter<@Nullable String>.Inner` to
    // `set`.
    // :: warning: [cast.unsafe]
    Object o3 = (ViewB<CovariantOuter<@Nullable String>.Inner>) nonNullView;
  }

  // Outer is not covariant, so a `ReadView<Outer<@NonNull String>.Inner>` is not a
  // `ReadView<Outer<@Nullable String>.Inner>`.
  void enclosingTypeArgumentDowncastToCovariantClass(View<Outer<@NonNull String>.Inner> v) {
    // :: warning: [cast.unsafe]
    Object o = (ReadView<Outer<@Nullable String>.Inner>) v;
  }

  @Covariant(0)
  interface EnclosingReadView<T> extends View<CovariantOuter<T>.Inner> {}

  interface EnclosingViewB<T> extends View<CovariantOuter<T>.Inner> {
    void set(T value);
  }

  // A value of type `View<CovariantOuter<@NonNull String>.Inner>` that is an EnclosingReadView is
  // an `EnclosingReadView<X>` for some subtype X of `@NonNull String`, which is an
  // `EnclosingReadView<@Nullable String>` because EnclosingReadView is covariant.
  void enclosingTypeArgumentDowncastToCovariantClassTypeParameter(
      View<CovariantOuter<@NonNull String>.Inner> nonNullView,
      View<CovariantOuter<@Nullable String>.Inner> nullableView) {
    Object o = (EnclosingReadView<@Nullable String>) nonNullView;
    // :: warning: [cast.unsafe]
    Object o2 = (EnclosingReadView<@NonNull String>) nullableView;
    // EnclosingViewB is not covariant, and it permits passing null to `set`.
    // :: warning: [cast.unsafe]
    Object o3 = (EnclosingViewB<@Nullable String>) nonNullView;
  }

  interface EnclosingViewA<T> extends View<CovariantOuter<T>.Inner> {}

  // EnclosingViewA fixes the type argument of View, so a value of type
  // `EnclosingViewA<@NonNull String>` that is an EnclosingViewB is an
  // `EnclosingViewB<@NonNull String>`.  EnclosingViewB is not covariant, and it permits passing
  // null to `set`.
  void enclosingTypeArgumentSidecast(EnclosingViewA<@NonNull String> a) {
    Object o = (EnclosingViewB<@NonNull String>) a;
    // :: warning: [cast.unsafe]
    Object o2 = (EnclosingViewB<@Nullable String>) a;
  }

  // The type argument of `nonNullSupers` is captured.  The result of the second cast would permit
  // adding an `Outer<@Nullable String>.Inner` to a list of `Outer<@NonNull String>.Inner`.
  void enclosingTypeArgumentSuperWildcardCast(
      List<? super Outer<@NonNull String>.Inner> nonNullSupers) {
    Object o = (List<? super Outer<@NonNull String>.Inner>) nonNullSupers;
    // :: warning: [cast.unsafe]
    Object o2 = (List<? super Outer<@Nullable String>.Inner>) nonNullSupers;
  }

  // The type argument of List is invariant, so the bounds of a wildcard within it must be the same,
  // including the type arguments of their enclosing types.  Otherwise, a
  // `CovariantOuter<@Nullable String>.Inner` could be stored through the result of the cast.
  void covariantEnclosingTypeArgumentWithinInvariantWildcard(
      List<List<? extends CovariantOuter<@NonNull String>.Inner>> nonNullLists) {
    Object o = (List<List<? extends CovariantOuter<@NonNull String>.Inner>>) nonNullLists;
    // :: warning: [cast.unsafe]
    Object o2 = (List<List<? extends CovariantOuter<@Nullable String>.Inner>>) nonNullLists;
    Object o3 =
        (List<? extends List<? extends CovariantOuter<@Nullable String>.Inner>>) nonNullLists;
  }

  <
          T extends Outer<@Nullable String>.Inner & Runnable,
          U extends Outer<@NonNull String>.Inner & Runnable>
      void enclosingTypeArgumentIntersectionUpcast(List<T> nullableInners, List<U> nonNullInners) {
    List<? extends Outer<@NonNull String>.Inner> l =
        (List<? extends Outer<@NonNull String>.Inner>) nonNullInners;
    List<? extends Outer<@NonNull String>.Inner> l2 =
        // :: warning: [cast.unsafe]
        (List<? extends Outer<@NonNull String>.Inner>) nullableInners;
  }

  <T extends Collection<@Nullable String>> void typeVariableArrayDowncast(T[] a) {
    // :: warning: [cast.unsafe]
    ArrayList<@NonNull String>[] l = (ArrayList<@NonNull String>[]) a;
    ArrayList<@Nullable String>[] l2 = (ArrayList<@Nullable String>[]) a;
  }

  @SuppressWarnings("rawtypes")
  static class RawChild extends ArrayList {}

  // javac 17 treats a cast to `? extends Object` from a non-Object type as unchecked.
  @SuppressWarnings("unchecked")
  void wildcardCastFromRawSupertype(RawChild rawChild) {
    List<?> list = (List<?>) rawChild;
    // RawChild's supertype List is raw, so it determines no type argument.
    // :: warning: [cast.unsafe]
    List<? extends @NonNull Object> list2 = (List<? extends @NonNull Object>) rawChild;
  }

  // javac reports an unchecked cast, though the cast from the first bound of T is checked.
  @SuppressWarnings("unchecked")
  <T extends Collection<@Nullable String> & Serializable>
      void intersectionTypeVariableArrayDowncast(T[] a) {
    // :: warning: [cast.unsafe]
    ArrayList<@NonNull String>[] l = (ArrayList<@NonNull String>[]) a;
    ArrayList<@Nullable String>[] l2 = (ArrayList<@Nullable String>[]) a;
  }

  // The second bound of T, rather than its erasure Serializable, checks the type argument of
  // ArrayList.  javac reports an unchecked cast.
  @SuppressWarnings("unchecked")
  <T extends Serializable & Collection<@Nullable String>>
      void intersectionSecondBoundTypeVariableArrayDowncast(T[] a) {
    // :: warning: [cast.unsafe]
    ArrayList<@NonNull String>[] l = (ArrayList<@NonNull String>[]) a;
    ArrayList<@Nullable String>[] l2 = (ArrayList<@Nullable String>[]) a;
  }

  // The erasure Runnable[] of T[] is unrelated to ArrayList[], so the second bound of T must be
  // compared with the cast type.  javac reports an unchecked cast.
  @SuppressWarnings("unchecked")
  <T extends Runnable & Collection<@Nullable String>>
      void intersectionUnrelatedErasureTypeVariableArrayDowncast(T[] a) {
    // :: warning: [cast.unsafe]
    ArrayList<@NonNull String>[] l = (ArrayList<@NonNull String>[]) a;
    ArrayList<@Nullable String>[] l2 = (ArrayList<@Nullable String>[]) a;
  }

  // The elements of the array may be null, although the bounds of T are non-null.
  @SuppressWarnings("unchecked")
  <T extends Runnable & @NonNull Collection<@NonNull String>>
      void intersectionUnrelatedErasureNullableTypeVariableArrayDowncast(@Nullable T[] a) {
    // :: warning: [cast.unsafe]
    @NonNull ArrayList<@NonNull String>[] l = (@NonNull ArrayList<@NonNull String>[]) a;
    @Nullable ArrayList<@NonNull String>[] l2 = (@Nullable ArrayList<@NonNull String>[]) a;
  }

  // An upcast.  The second bound of T, a generic interface, must be compared with the cast type.
  <T extends Serializable & Collection<@Nullable String>>
      void intersectionSecondBoundTypeVariableArrayUpcast(T[] a) {
    // :: warning: [cast.unsafe]
    Collection<@NonNull String>[] c = (Collection<@NonNull String>[]) a;
    Collection<@Nullable String>[] c2 = (Collection<@Nullable String>[]) a;
  }

  // javac 17 treats a cast to `? extends Object` from a non-Object type as unchecked.
  @SuppressWarnings("unchecked")
  void arrayDowncastFromNonArray(Object o) {
    @UnknownInitialization @Nullable String[] strings = (@UnknownInitialization @Nullable String[]) o;
    // The run-time check does not verify that the elements are non-null.
    // :: warning: [cast.unsafe]
    @NonNull String[] strings2 = (@NonNull String[]) o;
    // Every int is initialized and non-null, so the elements need no check.
    int[] ints = (int[]) o;
    Object lists = (@UnknownInitialization @Nullable List<?>[]) o;
    // :: warning: [cast.unsafe]
    Object lists2 = (@UnknownInitialization @Nullable List<? extends @NonNull Object>[]) o;
  }

  void nestedArrayDowncast(Object[] o) {
    @UnknownInitialization @Nullable String[][] strings = (@UnknownInitialization @Nullable String[][]) o;
    // The run-time check does not verify that the elements of the rows are non-null.
    // :: warning: [cast.unsafe]
    @NonNull String[][] strings2 = (@NonNull String[][]) o;
  }

  void nestedPrimitiveArrayDowncast(Object[] o) {
    // Every int is initialized and non-null, so the elements of the rows need no check.
    int[][] ints = (int[][]) o;
  }

  void threeDimensionalArrayDowncast(Object[] o, Object[][] o2) {
    // The element type of o determines the qualifiers of the String[][] components, but not those
    // of the String[] rows within them or of the String elements.
    Object strings =
        (@UnknownInitialization @Nullable String @NonNull [] @NonNull [] @UnknownInitialization @Nullable [])
            o;
    Object strings2 =
        // :: warning: [cast.unsafe]
        (@UnknownInitialization @Nullable String @NonNull [] @NonNull [] @UnknownInitialization @NonNull [])
            o;
    // :: warning: [cast.unsafe]
    Object strings3 = (@NonNull String[][][]) o;
    Object strings4 = (@UnknownInitialization @Nullable String[][][]) o2;
    // :: warning: [cast.unsafe]
    Object strings5 = (@NonNull String[][][]) o2;
  }

  void nonNullWildcardDowncastFromCollection(Collection<? extends @NonNull Object> c) {
    List<? extends @NonNull Object> list = (List<? extends @NonNull Object>) c;
  }

  void nullableWildcardDowncastFromCollection(Collection<? extends @Nullable Object> c) {
    // :: warning: [cast.unsafe]
    List<? extends @NonNull Object> list = (List<? extends @NonNull Object>) c;
  }

  void wildcardArrayDowncast(Object[] o) {
    List<?>[] lists = (List<?>[]) o;
    // :: warning: [cast.unsafe]
    List<? extends @NonNull Object>[] lists2 = (List<? extends @NonNull Object>[]) o;
  }

  void wildcardIntersectionDowncast(Object o) {
    Object x = (List<?> & Serializable) o;
    // :: warning: [cast.unsafe]
    Object y = (List<? extends @NonNull Object> & Serializable) o;
  }

  interface Extra<E> {}

  // javac 17 treats a cast to `? extends Object` from a non-Object type as unchecked.
  @SuppressWarnings("unchecked")
  void intersectionBoundUnrelatedToExpression(Collection<?> c) {
    Object x = (List<?> & Extra<?>) c;
    // :: warning: [cast.unsafe]
    Object y = (List<?> & Extra<? extends @NonNull Object>) c;
  }

  void fBoundedWildcardDowncast(Object o) {
    Enum<?> e = (Enum<?>) o;
    Comparable<?> c = (Comparable<?>) o;
  }

  // javac 17 treats a cast to `? extends Object` from a non-Object type as unchecked.
  @SuppressWarnings("unchecked")
  void unrelatedWildcardCast(Runnable r) {
    List<?> list = (List<?>) r;
    // :: warning: [cast.unsafe]
    List<? extends @NonNull Object> list2 = (List<? extends @NonNull Object>) r;
  }

  // javac 17 treats a cast to `? extends Object` from a non-Object type as unchecked.
  @SuppressWarnings("unchecked")
  void extendsObjectWildcardCast(Runnable r) {
    // `? extends @Nullable Object` is equivalent to `?`, so the checker reports no warning, even
    // when it runs on JDK 17.
    List<? extends @Nullable Object> list = (List<? extends @Nullable Object>) r;
  }

  <T extends Runnable & List<@NonNull String>> void upcastFromIntersectionSecondBound(T t) {
    List<@NonNull String> list = (List<@NonNull String>) t;
  }

  // javac treats a cast from an intersection whose first bound is generic as unchecked.
  @SuppressWarnings("unchecked")
  <T extends List<@NonNull String> & Runnable> void upcastFromIntersectionFirstBound(T t) {
    List<@NonNull String> list = (List<@NonNull String>) t;
  }

  <T extends Runnable & Collection<@NonNull String>> void downcastFromIntersectionSecondBound(T t) {
    List<@NonNull String> list = (List<@NonNull String>) t;
  }

  <T extends Runnable & Collection<@Nullable String>>
      void unsafeDowncastFromIntersectionSecondBound(T t) {
    // :: warning: [cast.unsafe]
    List<@NonNull String> list = (List<@NonNull String>) t;
  }

  // javac treats a cast from an intersection whose first bound is generic as unchecked.
  @SuppressWarnings("unchecked")
  <T extends Collection<@NonNull String> & Runnable> void downcastFromIntersectionFirstBound(T t) {
    List<@NonNull String> list = (List<@NonNull String>) t;
  }

  // javac treats a cast from an intersection whose first bound is generic as unchecked.
  @SuppressWarnings("unchecked")
  <T extends Collection<@Nullable String> & Runnable> void unsafeDowncastFromIntersectionFirstBound(
      T t) {
    // :: warning: [cast.unsafe]
    List<@NonNull String> list = (List<@NonNull String>) t;
  }

  void intersectionCastGenericSecondBound(List<@Nullable String> l, List<@NonNull String> nn) {
    Object o = (Runnable & List<@NonNull String>) nn;
    // :: warning: [cast.unsafe]
    Object o2 = (Runnable & List<@NonNull String>) l;
  }

  void intersectionCastGenericFirstBound(List<@Nullable String> l, List<@NonNull String> nn) {
    Object o = (List<@NonNull String> & Runnable) nn;
    // :: warning: [cast.unsafe]
    Object o2 = (List<@NonNull String> & Runnable) l;
  }

  interface A<T> extends Iterable<T> {}

  interface B<T> extends Iterable<T> {}

  void unsafeSidecast(A<@Nullable String> a) {
    // :: warning: [cast.unsafe]
    B<@NonNull String> b = (B<@NonNull String>) a;
  }

  void safeSidecast(A<@NonNull String> a) {
    B<@NonNull String> b = (B<@NonNull String>) a;
  }

  void safeSidecastNullable(A<@Nullable String> a) {
    B<@Nullable String> b = (B<@Nullable String>) a;
  }

  void sidecastToWildcard(A<@Nullable String> a) {
    B<?> b = (B<?>) a;
    // :: warning: [cast.unsafe]
    B<? extends @NonNull String> b2 = (B<? extends @NonNull String>) a;
  }

  void unsafeArraySidecast(A<@Nullable String>[] a) {
    // :: warning: [cast.unsafe]
    B<@NonNull String>[] b = (B<@NonNull String>[]) a;
  }

  void safeArraySidecast(A<@NonNull String>[] a) {
    B<@NonNull String>[] b = (B<@NonNull String>[]) a;
  }

  void arraySidecastComponentQualifier(@Nullable Runnable[] nullables, Runnable[] nonNulls) {
    // A component of the array can be null, so it is not a @NonNull Serializable.
    // :: warning: [cast.unsafe]
    Serializable[] s = (Serializable[]) nullables;
    Serializable[] s2 = (Serializable[]) nonNulls;
  }

  interface Fixed extends Iterable<@NonNull String> {}

  void unsafeSidecastToNonGeneric(A<? extends @Nullable CharSequence> a) {
    // Javac verifies that the Iterable type argument is String, but not that it is non-null.
    // :: warning: [cast.unsafe]
    Fixed f = (Fixed) a;
  }

  interface FixedNullable extends Iterable<@Nullable String> {}

  // Javac verifies that the Iterable type argument is String, but not its qualifiers.  The value of
  // `nullableA` can be an `A<@NonNull String>` or an `A<@Nullable String>`, and Iterable is
  // invariant, so neither cast from it is safe.  `@NonNull String` has no proper subtype in the
  // nullness hierarchy, but it does in the hierarchy of the Map Key Checker, which the Nullness
  // Checker runs.  The value of `a` can be an `A<@KeyFor("m") String>`, so the Map Key Checker
  // reports the cast to `Fixed`, which is an `Iterable<@UnknownKeyFor String>`.  See
  // SidecastFromWildcardUpperBound.java in directory tainting-checkcastelementtype for a safe cast.
  void sidecastToNonGenericFromUpperBound(
      A<? extends @NonNull String> a, A<? extends @Nullable String> nullableA) {
    // :: warning: [cast.unsafe]
    Fixed f = (Fixed) a;
    // :: warning: [cast.unsafe]
    FixedNullable f2 = (FixedNullable) a;
    // :: warning: [cast.unsafe]
    Fixed f3 = (Fixed) nullableA;
    // :: warning: [cast.unsafe]
    FixedNullable f4 = (FixedNullable) nullableA;
  }

  void safeSidecastToNonGeneric(A<@NonNull String> a) {
    Fixed f = (Fixed) a;
  }

  interface SharedNullable extends Shared<@Nullable String> {}

  void sidecastThroughOverwrittenQualifier(SharedNullable s) {
    // Shared<@Nullable T> does not determine the qualifier of T.
    // :: warning: [cast.unsafe]
    OverwritesQualifier<@NonNull String> o = (OverwritesQualifier<@NonNull String>) s;
  }

  interface SharedNonNull extends Shared<@NonNull String> {}

  void sidecastThroughPreservedQualifier(SharedNonNull s) {
    PreservesQualifier<@NonNull String> p = (PreservesQualifier<@NonNull String>) s;
  }

  @Covariant(0)
  interface View<T> {}

  interface ViewA<T> extends View<T> {}

  interface ViewB<T> extends View<T> {
    void set(T value);
  }

  void unsafeCovariantSidecast(ViewA<@NonNull String> a) {
    // View is covariant, but ViewB is not:  the cast would permit passing null to set().
    // :: warning: [cast.unsafe]
    ViewB<@Nullable String> b = (ViewB<@Nullable String>) a;
  }

  void safeCovariantSidecast(ViewA<@NonNull String> a) {
    ViewB<@NonNull String> b = (ViewB<@NonNull String>) a;
  }

  @Covariant(0)
  interface CovariantViewA<T> extends View<T> {}

  // The value of `a` can be a `CovariantViewA<@NonNull String>` and a `ViewB<@NonNull String>`, so
  // it is not necessarily a `ViewB<@Nullable String>`:  the cast would permit passing null to
  // `set`.
  void unsafeSidecastFromCovariant(CovariantViewA<@Nullable String> a) {
    // :: warning: [cast.unsafe]
    ViewB<@Nullable String> b = (ViewB<@Nullable String>) a;
    ViewB<? extends @Nullable String> b2 = (ViewB<? extends @Nullable String>) a;
  }

  @Covariant(0)
  interface CovariantListViewA<T> extends View<List<T>> {}

  interface ListViewB<T> extends View<List<T>> {
    void set(T value);
  }

  // The value of `a` can be a `CovariantListViewA<@NonNull String>` and a `ListViewB<@NonNull
  // String>`, whose View type argument is `List<@NonNull String>`, so it is not necessarily a
  // `ListViewB<@Nullable String>`:  the cast would permit passing null to `set`.
  void unsafeSidecastFromCovariantWithinInvariant(CovariantListViewA<@Nullable String> a) {
    // :: warning: [cast.unsafe]
    ListViewB<@Nullable String> b = (ListViewB<@Nullable String>) a;
  }

  // As for safeCovariantDowncastToSameTypeArgument, the declared lower bound of the type parameter
  // of ViewB excludes the proper subtypes of the type argument of `a`, such as `@KeyFor("m")
  // String` in the KeyFor Checker, so every ViewB that is a CovariantViewA<@NonNull String> is a
  // ViewB<@NonNull String>.
  void sidecastFromCovariantToSameTypeArgument(CovariantViewA<@NonNull String> a) {
    ViewB<@NonNull String> b = (ViewB<@NonNull String>) a;
    ViewB<? extends @NonNull String> b2 = (ViewB<? extends @NonNull String>) a;
  }

  // ViewA fixes the type argument of View, so the value of `a` is a `ReadView<@NonNull String>`,
  // which is a `ReadView<@Nullable String>` because ReadView is covariant.  See
  // unsafeCovariantSidecast for a cast to the class ViewB, which is not covariant.
  void covariantSidecastToCovariantClass(
      ViewA<@NonNull String> a, ViewA<@Nullable String> nullableA) {
    ReadView<@Nullable String> r = (ReadView<@Nullable String>) a;
    // :: warning: [cast.unsafe]
    ReadView<@NonNull String> r2 = (ReadView<@NonNull String>) nullableA;
  }

  // The value of `a` is a `CovariantViewA<X>` and a `ReadView<X>` for some subtype X of `@Nullable
  // String`, which is a `ReadView<@Nullable String>` because ReadView is covariant.
  void sidecastFromCovariantToCovariantClass(CovariantViewA<@Nullable String> a) {
    ReadView<@Nullable String> r = (ReadView<@Nullable String>) a;
    // :: warning: [cast.unsafe]
    ReadView<@NonNull String> r2 = (ReadView<@NonNull String>) a;
  }

  interface FixedNonNullView extends View<@NonNull String> {}

  interface FixedNullableView extends View<@Nullable String> {}

  void covariantFixedSidecast(FixedNonNullView a) {
    // FixedNullableView has no type argument, so the covariance of View makes the cast safe.
    FixedNullableView b = (FixedNullableView) a;
  }

  void unsafeFixedSidecast(FixedNullableView a) {
    // :: warning: [cast.unsafe]
    FixedNonNullView b = (FixedNonNullView) a;
  }

  void unsafeCovariantDowncast(View<@NonNull String> v) {
    // :: warning: [cast.unsafe]
    ViewB<@Nullable String> b = (ViewB<@Nullable String>) v;
  }

  // In each hierarchy, the qualifier on the type argument of `v` is a subtype of the declared lower
  // bound of the type parameter of ViewB, so every ViewB that is a View<@NonNull String> is a
  // ViewB<@NonNull String>.  For example, in the KeyFor Checker, the declared lower bound is
  // @UnknownKeyFor, so ViewB<@KeyFor("m") String> is not a valid type.
  void safeCovariantDowncastToSameTypeArgument(View<@NonNull String> v) {
    ViewB<@NonNull String> b = (ViewB<@NonNull String>) v;
  }

  // TypeHierarchy#isSubtype ignores the type arguments of Class, so @NonNull Class<? extends
  // @Nullable String> has no proper subtype, as @NonNull String has none.
  void safeCovariantDowncastToClassTypeArgument(
      View<@NonNull Class<? extends @Nullable String>> v) {
    ViewB<@NonNull Class<? extends @Nullable String>> b =
        (ViewB<@NonNull Class<? extends @Nullable String>>) v;
  }

  void safeCovariantDowncastToWildcard(View<@NonNull String> v) {
    ViewB<? extends @NonNull String> b = (ViewB<? extends @NonNull String>) v;
  }

  // The value of `v` can be a `ViewB<@NonNull String>`, so it is not necessarily a
  // `ViewB<@Nullable String>`:  the cast would permit passing null to `set`.
  void unsafeCovariantDowncastToSameTypeArgument(View<@Nullable String> v) {
    // :: warning: [cast.unsafe]
    ViewB<@Nullable String> b = (ViewB<@Nullable String>) v;
    ViewB<? extends @Nullable String> b2 = (ViewB<? extends @Nullable String>) v;
    ViewB<?> b3 = (ViewB<?>) v;
  }

  // The primary annotation of a wildcard is its lower bound, so the value of `v`, which can be a
  // `ViewB<@NonNull String>`, is not necessarily a `ViewB<@Nullable ? extends @Nullable String>`.
  void unsafeCovariantDowncastToNullableLowerBound(View<@Nullable String> v) {
    // :: warning: [cast.unsafe]
    ViewB<@Nullable ? extends @Nullable String> b = (ViewB<@Nullable ? extends @Nullable String>) v;
  }

  void covariantUpcast(ViewA<@NonNull String> a) {
    View<@Nullable String> v = (View<@Nullable String>) a;
  }

  interface Marker<U> {}

  interface MarkedB<T> extends Iterable<T>, Marker<String> {}

  interface MarkerOnly extends Marker<String> {}

  // javac treats a cast from an intersection whose first bound is generic as unchecked.
  @SuppressWarnings("unchecked")
  <X extends A<? extends @Nullable CharSequence> & MarkerOnly> void sidecastThroughSkippedSupertype(
      X x) {
    // The Iterable view of A is not compared, because its Java type differs from that of MarkedB,
    // and Marker<String> does not determine the type argument of MarkedB.
    // :: warning: [cast.unsafe]
    MarkedB<@NonNull String> b = (MarkedB<@NonNull String>) x;
  }

  // javac treats a cast from an intersection whose first bound is generic as unchecked.
  @SuppressWarnings("unchecked")
  <X extends A<@NonNull String> & MarkerOnly> void sidecastThroughComparedSupertype(X x) {
    MarkedB<@NonNull String> b = (MarkedB<@NonNull String>) x;
  }

  interface FixedView extends View<@Nullable String> {}

  // The declaration of FixedView fixes the type argument of View, so every FixedView is a
  // View<@Nullable String>.
  void covariantDowncastToFixedTypeArgument(View<@Nullable String> v) {
    FixedView f = (FixedView) v;
  }

  interface FixedWildcardView extends View<@Nullable List<?>> {}

  // The declaration of FixedWildcardView fixes the type argument of View, including the wildcard,
  // so every FixedWildcardView is a View<@Nullable List<?>>.
  void covariantDowncastToFixedWildcardTypeArgument(View<@Nullable List<?>> v) {
    FixedWildcardView f = (FixedWildcardView) v;
  }

  interface WildcardBoundView<T> extends View<@Nullable List<? extends T>> {}

  // The value of `v` can be a `WildcardBoundView<@NonNull String>`, because View is covariant and
  // List<? extends @NonNull String> is a subtype of List<? extends @Nullable String>.
  void unsafeCovariantDowncastToWildcardBoundTypeArgument(
      View<@Nullable List<? extends @Nullable String>> v) {
    // :: warning: [cast.unsafe]
    WildcardBoundView<@Nullable String> w = (WildcardBoundView<@Nullable String>) v;
  }

  interface NestedView<T> extends View<@Nullable List<T>> {}

  // The declaration of NestedView fixes the qualifier of List, and the invariant type argument of
  // List determines T, so every NestedView that is a View<@Nullable List<@Nullable String>> is a
  // NestedView<@Nullable String>.
  void covariantDowncastToNestedTypeArgument(View<@Nullable List<@Nullable String>> v) {
    NestedView<@Nullable String> n = (NestedView<@Nullable String>) v;
  }

  interface NestedCovariantView<T> extends View<@Nullable View<T>> {}

  // The value of `v` can be a `NestedCovariantView<@NonNull String>`, because View is covariant.
  void unsafeCovariantDowncastToNestedTypeArgument(View<@Nullable View<@Nullable String>> v) {
    // :: warning: [cast.unsafe]
    NestedCovariantView<@Nullable String> n = (NestedCovariantView<@Nullable String>) v;
  }

  @Covariant(0)
  interface ReadView<T> extends View<T> {}

  // The value of `v` can be a `ReadView<@NonNull String>`, which is a `ReadView<@Nullable String>`
  // because ReadView is covariant.
  void covariantDowncastToCovariantClass(View<@Nullable String> v) {
    ReadView<@Nullable String> r = (ReadView<@Nullable String>) v;
  }

  // The value of `v` is a `ReadView<X>` for some subtype X of `@NonNull String`, which is a
  // `ReadView<@Nullable String>` because ReadView is covariant.
  void covariantDowncastToCovariantClassSupertypeArgument(View<@NonNull String> v) {
    ReadView<@Nullable String> r = (ReadView<@Nullable String>) v;
  }

  void unsafeCovariantDowncastToCovariantClass(View<@Nullable String> v) {
    // :: warning: [cast.unsafe]
    ReadView<@NonNull String> r = (ReadView<@NonNull String>) v;
  }

  // The value of `v` is a `ReadView<X>` for some subtype X of `@Nullable String`, which is a
  // `ReadView<@Nullable String>` because ReadView is covariant, and so a `ReadView<? super
  // @Nullable String>`.  ViewB is not covariant, so a `ViewB<@NonNull String>` is not a `ViewB<?
  // super @Nullable String>`.
  void covariantDowncastToCovariantClassLowerBoundedWildcard(
      View<@Nullable String> v, View<@NonNull String> nonNullView) {
    ReadView<? super @Nullable String> r = (ReadView<? super @Nullable String>) v;
    ReadView<? super @Nullable String> r2 = (ReadView<? super @Nullable String>) nonNullView;
    // :: warning: [cast.unsafe]
    ViewB<? super @Nullable String> b = (ViewB<? super @Nullable String>) v;
  }

  @Covariant(0)
  interface NestedReadView<T> extends View<@Nullable View<T>> {}

  // The value of `v` is a `NestedReadView<X>` for some subtype X of `@NonNull String`, because View
  // is covariant.  It is a `NestedReadView<@Nullable String>`, because NestedReadView is covariant.
  void covariantDowncastToNestedCovariantClass(View<@Nullable View<@NonNull String>> v) {
    NestedReadView<@Nullable String> n = (NestedReadView<@Nullable String>) v;
  }

  @Covariant(0)
  interface WildcardBoundReadView<T> extends View<@Nullable List<? extends T>> {}

  // The value of `v` is a `WildcardBoundReadView<X>` for some subtype X of `@NonNull String`.  It
  // is a `WildcardBoundReadView<@Nullable String>`, because WildcardBoundReadView is covariant.
  void covariantDowncastToWildcardBoundCovariantClass(
      View<@Nullable List<? extends @NonNull String>> v) {
    WildcardBoundReadView<@Nullable String> w = (WildcardBoundReadView<@Nullable String>) v;
  }

  @Covariant(0)
  interface View2<A, B> {}

  interface Both<T> extends View2<T, T> {}

  // The invariant second type argument of View2 determines T, so every Both that is a
  // View2<@Nullable String, @Nullable String> is a Both<@Nullable String>.
  void covariantDowncastDeterminedByInvariantArgument(View2<@Nullable String, @Nullable String> v) {
    Both<@Nullable String> b = (Both<@Nullable String>) v;
  }

  interface First<T> extends View2<T, String> {}

  // T occurs only at a covariant position, so the value of `v` can be a `First<@NonNull String>`.
  void unsafeCovariantDowncastNotDetermined(View2<@Nullable String, String> v) {
    // :: warning: [cast.unsafe]
    First<@Nullable String> f = (First<@Nullable String>) v;
  }

  @Covariant(0)
  interface CovariantFirstView2<A, B> extends View2<A, B> {}

  // The value of `c` is a `CovariantFirstView2<X, @Nullable String>` for some subtype X of
  // `@Nullable String`.  CovariantFirstView2 fixes the invariant second type argument of View2,
  // which determines T, so every Both that is such a value is a `Both<@Nullable String>`.
  void sidecastDeterminedByInvariantArgument(
      CovariantFirstView2<@Nullable String, @Nullable String> c) {
    Both<@Nullable String> b = (Both<@Nullable String>) c;
    // :: warning: [cast.unsafe]
    Both<@NonNull String> b2 = (Both<@NonNull String>) c;
  }

  // The value of `c` is a `CovariantFirstView2<X, @NonNull String>` for some subtype X of
  // `@Nullable String`.  The invariant second type argument of View2 determines T, so every Both
  // that is such a value is a `Both<@NonNull String>`, and X is `@NonNull String`.
  void sidecastDeterminedByUnequalInvariantArgument(
      CovariantFirstView2<@Nullable String, @NonNull String> c) {
    Both<@NonNull String> b = (Both<@NonNull String>) c;
    // :: warning: [cast.unsafe]
    Both<@Nullable String> b2 = (Both<@Nullable String>) c;
  }

  // T occurs only at the covariant first position of View2, so the value of `c` can be a
  // `CovariantFirstView2<@NonNull String, String>` and a `First<@NonNull String>`.
  void unsafeSidecastNotDeterminedByInvariantArgument(
      CovariantFirstView2<@Nullable String, String> c) {
    // :: warning: [cast.unsafe]
    First<@Nullable String> f = (First<@Nullable String>) c;
  }

  interface BothEnclosing<T> extends View2<CovariantOuter<T>.Inner, T> {}

  // The invariant second type argument of View2 determines T, so every BothEnclosing that is a
  // `View2<CovariantOuter<@Nullable String>.Inner, @NonNull String>` is a
  // `BothEnclosing<@NonNull String>`.
  void covariantEnclosingDowncastDeterminedByInvariantArgument(
      View2<CovariantOuter<@Nullable String>.Inner, @NonNull String> v) {
    BothEnclosing<@NonNull String> b = (BothEnclosing<@NonNull String>) v;
  }

  interface FirstEnclosing<T> extends View2<CovariantOuter<T>.Inner, String> {}

  // T occurs only at a covariant position, so the value of `v` can be a
  // `FirstEnclosing<@Nullable String>`.
  void unsafeCovariantEnclosingDowncastNotDetermined(
      View2<CovariantOuter<@Nullable String>.Inner, String> v) {
    // :: warning: [cast.unsafe]
    FirstEnclosing<@NonNull String> f = (FirstEnclosing<@NonNull String>) v;
  }

  interface ListEnclosing<T> extends View<List<Outer<T>.Inner>> {}

  // The type argument of List determines T, but TypeHierarchy#isSubtype does not compare the type
  // argument of the enclosing type Outer<T>, so only the comparison of the enclosing type arguments
  // shows that the value of `v` is a `ListEnclosing<@Nullable String>`.
  void unsafeEnclosingDowncastDeterminedWithinCovariantArgument(
      View<List<Outer<@Nullable String>.Inner>> v) {
    // :: warning: [cast.unsafe]
    ListEnclosing<@NonNull String> l = (ListEnclosing<@NonNull String>) v;
  }

  @Covariant({0, 1})
  static class CovariantOuter2<A, B> {
    class Inner {}
  }

  interface FixedFirstEnclosing<T> extends View<CovariantOuter2<@NonNull String, T>.Inner> {}

  // The declaration fixes the first type argument of CovariantOuter2, so a value of type
  // `View<CovariantOuter2<@Nullable String, @NonNull String>.Inner>` that is a FixedFirstEnclosing
  // is a `FixedFirstEnclosing<@NonNull String>`.  The second type argument of CovariantOuter2 still
  // constrains T.
  void covariantEnclosingDowncastFixedByDeclaration(
      View<CovariantOuter2<@Nullable String, @NonNull String>.Inner> v,
      View<CovariantOuter2<@NonNull String, @Nullable String>.Inner> v2) {
    Object o = (FixedFirstEnclosing<@NonNull String>) v;
    // :: warning: [cast.unsafe]
    Object o2 = (FixedFirstEnclosing<@NonNull String>) v2;
  }

  // The invariant second type argument of View2 determines T, so every Both that is a
  // View2<@Nullable String, @NonNull String> is a Both<@NonNull String>, even though the covariant
  // first type argument is wider.
  void covariantDowncastDeterminedByNarrowerInvariantArgument(
      View2<@Nullable String, @NonNull String> v, View2<@Nullable String, @NonNull String>[] a) {
    Both<@NonNull String> b = (Both<@NonNull String>) v;
    Both<@NonNull String>[] ba = (Both<@NonNull String>[]) a;
  }

  // The invariant second type argument of View2 determines T to be @Nullable String.
  void unsafeCovariantDowncastDeterminedByInvariantArgument(
      View2<@Nullable String, @Nullable String> v) {
    // :: warning: [cast.unsafe]
    Both<@NonNull String> b = (Both<@NonNull String>) v;
  }

  // T occurs only at a covariant position, so the value of `v` can be a `First<@Nullable String>`.
  void unsafeCovariantDowncastNotDeterminedToNarrowerArgument(View2<@Nullable String, String> v) {
    // :: warning: [cast.unsafe]
    First<@NonNull String> f = (First<@NonNull String>) v;
  }

  interface MidNullable<E> extends View2<E, @Nullable E> {}

  interface IndirectNullable<T> extends MidNullable<T> {}

  // The second type argument of View2 is @Nullable whatever T is, even through the indirect
  // supertype MidNullable, so it does not determine T.  The value of `v` can be an
  // `IndirectNullable<@Nullable String>`.
  void unsafeCovariantDowncastThroughIndirectSupertype(
      View2<@Nullable String, @Nullable String> v) {
    // :: warning: [cast.unsafe]
    IndirectNullable<@NonNull String> i = (IndirectNullable<@NonNull String>) v;
  }

  interface EnclosingOnly<T> extends View2<T, Outer<T>.Inner> {}

  // The cast check compares the type argument of the enclosing type Outer<T> within the invariant
  // second type argument of View2, so it determines T.
  void covariantDowncastDeterminedOnlyByEnclosingType(
      View2<@Nullable String, Outer<@Nullable String>.Inner> v) {
    EnclosingOnly<@Nullable String> e = (EnclosingOnly<@Nullable String>) v;
  }

  // The value of `v` is an `EnclosingOnly<@Nullable String>`.
  void unsafeCovariantDowncastDeterminedOnlyByEnclosingType(
      View2<@Nullable String, Outer<@Nullable String>.Inner> v) {
    // :: warning: [cast.unsafe]
    EnclosingOnly<@NonNull String> e = (EnclosingOnly<@NonNull String>) v;
  }

  interface FixedFirstEnclosingOnly<T> extends View2<@NonNull T, Outer<T>.Inner> {
    T get();
  }

  // The declaration fixes the qualifier of the first type argument of View2, so only the type
  // argument of the enclosing type Outer<T> checks T.  It shows that the value of `v` is a
  // `FixedFirstEnclosingOnly<@Nullable String>`.
  void unsafeFixedQualifierDowncastDeterminedOnlyByEnclosingType(
      View2<@Nullable String, Outer<@Nullable String>.Inner> v) {
    // :: warning: [cast.unsafe]
    FixedFirstEnclosingOnly<@NonNull String> f = (FixedFirstEnclosingOnly<@NonNull String>) v;
  }

  interface EnclosingOnlyInvariant<T> extends View2<String, Outer<T>.Inner> {
    T get();
  }

  // TypeHierarchy#isSubtype does not compare the type argument of the enclosing type Outer<T>, but
  // the cast check does, so it checks T.
  void downcastCheckedOnlyByNestedEnclosingType(
      View2<String, Outer<@NonNull String>.Inner> v,
      View2<String, Outer<@Nullable String>.Inner> v2) {
    EnclosingOnlyInvariant<@NonNull String> e = (EnclosingOnlyInvariant<@NonNull String>) v;
    EnclosingOnlyInvariant<@NonNull String> e2 =
        // :: warning: [cast.unsafe]
        (EnclosingOnlyInvariant<@NonNull String>) v2;
  }

  interface FixedFirstInvariantSecond<T> extends View2<@NonNull T, T> {
    T get();
  }

  // The declaration fixes the qualifier of the first type argument of View2, and the invariant
  // second type argument determines T.
  void fixedQualifierDowncastDeterminedByInvariantArgument(
      View2<@Nullable String, @NonNull String> v) {
    FixedFirstInvariantSecond<@NonNull String> f = (FixedFirstInvariantSecond<@NonNull String>) v;
  }

  interface ExactView<T> {}

  interface ViewAndExact<T> extends View<T>, ExactView<T> {}

  // The invariant bound ExactView<@Nullable String> of X determines T, so every ViewAndExact that
  // is
  // an X is a ViewAndExact<@Nullable String>.  javac treats a cast from an intersection whose first
  // bound is generic as unchecked.
  @SuppressWarnings("unchecked")
  <X extends View<@Nullable String> & ExactView<@Nullable String>>
      void covariantDowncastDeterminedByOtherBound(X x) {
    ViewAndExact<@Nullable String> v = (ViewAndExact<@Nullable String>) x;
  }

  // Without the bound ExactView, the value of `v` can be a `ViewAndExact<@NonNull String>`.
  void unsafeCovariantDowncastNotDeterminedByOtherBound(View<@Nullable String> v) {
    // :: warning: [cast.unsafe]
    ViewAndExact<@Nullable String> e = (ViewAndExact<@Nullable String>) v;
  }

  // Runnable[] is unrelated to ViewAndExact[], so the cast compares each bound of X separately.
  // The invariant bound ExactView<@Nullable String> of X determines T in the comparison of the
  // bound View<@Nullable String>, too.
  @SuppressWarnings("unchecked")
  <X extends Runnable & View<@Nullable String> & ExactView<@Nullable String>>
      void covariantArrayDowncastDeterminedByOtherBound(X[] x) {
    ViewAndExact<@Nullable String>[] v = (ViewAndExact<@Nullable String>[]) x;
  }

  // Without the bound ExactView, an element of `x` can be a `ViewAndExact<@NonNull String>`.
  @SuppressWarnings("unchecked")
  <X extends Runnable & View<@Nullable String>>
      void unsafeCovariantArrayDowncastNotDeterminedByOtherBound(X[] x) {
    // :: warning: [cast.unsafe]
    ViewAndExact<@Nullable String>[] v = (ViewAndExact<@Nullable String>[]) x;
  }

  @Covariant({0, 1})
  interface CovariantView2<A, B> {}

  interface FixedFirstQualifier<E> extends CovariantView2<@Nullable E, E> {}

  // The declaration fixes the qualifier of the first type argument of CovariantView2 to @Nullable,
  // whatever E is, and the second type argument forces E to be @NonNull String.
  void covariantDowncastDeclarationFixedQualifier(
      CovariantView2<@Nullable String, @NonNull String> v) {
    FixedFirstQualifier<@NonNull String> f = (FixedFirstQualifier<@NonNull String>) v;
  }

  // The value of `v` can be a `FixedFirstQualifier<@NonNull String>`.
  void unsafeCovariantDowncastDeclarationFixedQualifier(
      CovariantView2<@Nullable String, @Nullable String> v) {
    // :: warning: [cast.unsafe]
    FixedFirstQualifier<@Nullable String> f = (FixedFirstQualifier<@Nullable String>) v;
  }

  interface FixedFirstNonNullQualifier<E> extends CovariantView2<@NonNull E, E> {}

  // The declaration fixes the qualifier of the first type argument of CovariantView2 to @NonNull,
  // whatever E is, so the wider first type argument of `v` does not matter.  The second type
  // argument forces E to be @NonNull String.
  void covariantDowncastDeclarationFixedNarrowerQualifier(
      CovariantView2<@Nullable String, @NonNull String> v) {
    FixedFirstNonNullQualifier<@NonNull String> f = (FixedFirstNonNullQualifier<@NonNull String>) v;
  }

  // The value of `v` can be a `FixedFirstNonNullQualifier<@Nullable String>`.
  void unsafeCovariantDowncastDeclarationFixedNarrowerQualifier(
      CovariantView2<@Nullable String, @Nullable String> v) {
    // :: warning: [cast.unsafe]
    FixedFirstNonNullQualifier<@NonNull String> f = (FixedFirstNonNullQualifier<@NonNull String>) v;
  }

  interface IndirectFixedFirstQualifier<T> extends FixedFirstQualifier<T> {}

  // As for covariantDowncastDeclarationFixedQualifier, through the indirect supertype
  // FixedFirstQualifier.
  void covariantDowncastIndirectDeclarationFixedQualifier(
      CovariantView2<@Nullable String, @NonNull String> v) {
    IndirectFixedFirstQualifier<@NonNull String> f =
        (IndirectFixedFirstQualifier<@NonNull String>) v;
  }

  // The value of `v` can be an `IndirectFixedFirstQualifier<@Nullable String>`.
  void unsafeCovariantDowncastIndirectDeclarationFixedQualifier(
      CovariantView2<@Nullable String, @Nullable String> v) {
    IndirectFixedFirstQualifier<@NonNull String> f =
        // :: warning: [cast.unsafe]
        (IndirectFixedFirstQualifier<@NonNull String>) v;
  }

  interface ClassLowerBoundView<T> extends View<CovariantView2<Class<? super T>, T>> {}

  // The qualifiers of the type arguments of Class never matter, so the lower bound `? super T`
  // need not be determined.  The second type argument of CovariantView2 is still compared.
  void covariantDowncastClassTypeArgument(
      View<CovariantView2<Class<? super @NonNull String>, @NonNull String>> v) {
    Object c = (ClassLowerBoundView<@NonNull String>) v;
  }

  // The value of `v` can be a `ClassLowerBoundView<@Nullable String>`.
  void unsafeCovariantDowncastClassTypeArgument(
      View<CovariantView2<Class<? super @NonNull String>, @Nullable String>> v) {
    // :: warning: [cast.unsafe]
    Object c = (ClassLowerBoundView<@NonNull String>) v;
  }

  // The declaration of FixedNonNullView fixes the type argument of View, and a
  // View<@NonNull String> is a View<@Nullable String>, so `v` can be a FixedNonNullView.
  void covariantDowncastToNarrowerFixedTypeArgument(View<@Nullable String> v) {
    FixedNonNullView f = (FixedNonNullView) v;
  }

  interface FixedNestedFirstView<T> extends View<View2<@NonNull String, T>> {}

  // The declaration of FixedNestedFirstView fixes the first type argument of View2, so the wider
  // first type argument within `v` does not matter.  The second type argument of View2 is
  // invariant, so it forces T to be @NonNull String.
  void covariantDowncastDeclarationFixedNestedTypeArgument(
      View<View2<@Nullable String, @NonNull String>> v) {
    Object f = (FixedNestedFirstView<@NonNull String>) v;
  }

  // The value of `v` is a FixedNestedFirstView<@Nullable String>.
  void unsafeCovariantDowncastDeclarationFixedNestedTypeArgument(
      View<View2<@Nullable String, @Nullable String>> v) {
    // :: warning: [cast.unsafe]
    Object f = (FixedNestedFirstView<@NonNull String>) v;
  }

  interface FixedNestedQualifierView<T> extends View<View2<@NonNull T, T>> {}

  // The declaration of FixedNestedQualifierView fixes the qualifier of the first type argument of
  // View2, so the wider first type argument within `v` does not matter.  The second type argument
  // of View2 is invariant, so it forces T to be @NonNull String.
  void covariantDowncastDeclarationFixedNestedQualifier(
      View<View2<@Nullable String, @NonNull String>> v) {
    Object f = (FixedNestedQualifierView<@NonNull String>) v;
  }

  // The value of `v` is a FixedNestedQualifierView<@Nullable String>.
  void unsafeCovariantDowncastDeclarationFixedNestedQualifier(
      View<View2<@Nullable String, @Nullable String>> v) {
    // :: warning: [cast.unsafe]
    Object f = (FixedNestedQualifierView<@NonNull String>) v;
  }

  @Covariant(0)
  static class CovariantOuterOfInvariant<X> {
    class Member<Y> {}
  }

  static class MemberChild<T> extends CovariantOuterOfInvariant<T>.Member<T> {
    MemberChild(CovariantOuterOfInvariant<T> outer) {
      outer.super();
    }
  }

  // The invariant type argument of Member forces T to be @NonNull String, so the value's enclosing
  // type argument is @NonNull String too, although that of `m` is @Nullable String.
  void covariantEnclosingTypeArgumentDeterminedByInvariantMember(
      CovariantOuterOfInvariant<@Nullable String>.Member<@NonNull String> m) {
    Object c = (MemberChild<@NonNull String>) m;
  }

  // The invariant type argument of Member forces T to be @Nullable String.
  void unsafeCovariantEnclosingTypeArgumentDeterminedByInvariantMember(
      CovariantOuterOfInvariant<@Nullable String>.Member<@Nullable String> m) {
    // :: warning: [cast.unsafe]
    Object c = (MemberChild<@NonNull String>) m;
  }

  static class PartlyDeterminedMemberChild<T, U>
      extends CovariantOuterOfInvariant<CovariantView2<T, U>>.Member<T> {
    PartlyDeterminedMemberChild(CovariantOuterOfInvariant<CovariantView2<T, U>> outer) {
      outer.super();
    }
  }

  // The invariant type argument of Member forces T to be @NonNull String, so the first type
  // argument of CovariantView2 within the value's enclosing type is @NonNull String too.  U is not
  // determined, so the second type argument of CovariantView2 is compared.
  void covariantEnclosingTypeArgumentPartlyDeterminedByInvariantMember(
      CovariantOuterOfInvariant<CovariantView2<@Nullable String, @NonNull String>>.Member<
              @NonNull String>
          m) {
    Object c = (PartlyDeterminedMemberChild<@NonNull String, @NonNull String>) m;
  }

  // The value of `m` can be a PartlyDeterminedMemberChild<@NonNull String, @Nullable String>.
  void unsafeCovariantEnclosingTypeArgumentPartlyDeterminedByInvariantMember(
      CovariantOuterOfInvariant<CovariantView2<@Nullable String, @Nullable String>>.Member<
              @NonNull String>
          m) {
    // :: warning: [cast.unsafe]
    Object c = (PartlyDeterminedMemberChild<@NonNull String, @NonNull String>) m;
  }

  static class FixedEnclosingMemberChild<T, U>
      extends CovariantOuterOfInvariant<CovariantView2<@NonNull String, U>>.Member<T> {
    FixedEnclosingMemberChild(CovariantOuterOfInvariant<CovariantView2<@NonNull String, U>> outer) {
      outer.super();
    }
  }

  // The declaration of FixedEnclosingMemberChild fixes the first type argument of CovariantView2
  // within the enclosing type, so the wider first type argument within `m` does not matter.
  void covariantEnclosingTypeArgumentDeclarationFixedPart(
      CovariantOuterOfInvariant<CovariantView2<@Nullable String, @NonNull String>>.Member<
              @NonNull String>
          m) {
    Object c = (FixedEnclosingMemberChild<@NonNull String, @NonNull String>) m;
  }

  // The value of `m` can be a FixedEnclosingMemberChild<@NonNull String, @Nullable String>.
  void unsafeCovariantEnclosingTypeArgumentDeclarationFixedPart(
      CovariantOuterOfInvariant<CovariantView2<@Nullable String, @Nullable String>>.Member<
              @NonNull String>
          m) {
    // :: warning: [cast.unsafe]
    Object c = (FixedEnclosingMemberChild<@NonNull String, @NonNull String>) m;
  }

  @Covariant(0)
  interface Box<E> {}

  @Covariant(0)
  static final class FinalBox<E> {}

  // The bound of X contains X, so the check whether X has a proper subtype must terminate.  It
  // conservatively treats X as having a proper subtype, so the cast is reported.
  <X extends FinalBox<X>> void selfBoundedFinalCovariantTypeVariable(View<X> v) {
    // :: warning: [cast.unsafe]
    ViewB<X> b = (ViewB<X>) v;
  }

  @Covariant(0)
  interface BoxReadView<T> extends View<Box<? extends T>> {}

  // The value of `v` is a `BoxReadView<X>` for some subtype X of `@Nullable String`, which is a
  // `BoxReadView<@Nullable String>` because BoxReadView is covariant.
  void covariantDowncastToNestedWildcardCovariantClass(View<Box<? extends @Nullable String>> v) {
    BoxReadView<@Nullable String> r = (BoxReadView<@Nullable String>) v;
  }

  interface BoxView<T> extends View<Box<? extends T>> {}

  // The value of `v` can be a `BoxView<@NonNull String>`.
  void unsafeCovariantDowncastToNestedWildcard(View<Box<? extends @Nullable String>> v) {
    // :: warning: [cast.unsafe]
    BoxView<@Nullable String> b = (BoxView<@Nullable String>) v;
  }

  // A negative index in @Covariant refers to no type parameter.
  @Covariant(-1)
  interface NegativeCovariantView<T> extends View<T> {}

  void castToNegativeCovariantIndex(View<@Nullable String> v) {
    // :: warning: [cast.unsafe]
    NegativeCovariantView<@Nullable String> n = (NegativeCovariantView<@Nullable String>) v;
    NegativeCovariantView<? extends @Nullable String> n2 =
        (NegativeCovariantView<? extends @Nullable String>) v;
  }

  void unsafeCovariantArrayDowncast(View<@NonNull String>[] v) {
    // :: warning: [cast.unsafe]
    ViewB<@Nullable String>[] b = (ViewB<@Nullable String>[]) v;
  }

  // See safeCovariantDowncastToSameTypeArgument.
  void safeCovariantArrayDowncastToSameTypeArgument(View<@NonNull String>[] v) {
    ViewB<@NonNull String>[] b = (ViewB<@NonNull String>[]) v;
  }

  void safeCovariantArrayDowncastToWildcard(View<@NonNull String>[] v) {
    ViewB<? extends @NonNull String>[] b = (ViewB<? extends @NonNull String>[]) v;
  }

  void unsafeEnclosingTypeArgumentArrayUpcast(Outer<@Nullable String>.Inner[] inner) {
    // :: warning: [cast.unsafe]
    Outer<@NonNull String>.Inner[] inner2 = (Outer<@NonNull String>.Inner[]) inner;
  }

  static class EnclosingTypeSubclass<T> extends Outer<T>.Inner {
    EnclosingTypeSubclass(Outer<T> outer) {
      outer.super();
    }
  }

  void downcastThroughEnclosingTypeArgument(
      Outer<@NonNull String>.Inner inner, Outer<@Nullable String>.Inner nullableInner) {
    // The enclosing type Outer<T> of Outer<T>.Inner determines the type argument of
    // EnclosingTypeSubclass, so the type arguments of the enclosing types are compared.
    EnclosingTypeSubclass<@NonNull String> s = (EnclosingTypeSubclass<@NonNull String>) inner;
    EnclosingTypeSubclass<@NonNull String> s2 =
        // :: warning: [cast.unsafe]
        (EnclosingTypeSubclass<@NonNull String>) nullableInner;
  }

  interface SharedA<T> extends Shared<Outer<T>.Inner> {}

  interface SharedB<T> extends Shared<Outer<T>.Inner> {
    T get();
  }

  void unsafeSidecastThroughEnclosingTypeArgument(SharedA<@Nullable String> a) {
    // :: warning: [cast.unsafe]
    SharedB<@NonNull String> b = (SharedB<@NonNull String>) a;
  }

  void safeSidecastThroughEnclosingTypeArgument(SharedA<@NonNull String> a) {
    SharedB<@NonNull String> b = (SharedB<@NonNull String>) a;
  }

  // javac 17 treats a cast to `? extends Object` from a non-Object type as unchecked.
  @SuppressWarnings("unchecked")
  void wildcardMultidimensionalArrayDowncast(Object[] o) {
    // The run-time check does not verify the elements of the rows, so they must be
    // @UnknownInitialization @Nullable, as in nestedArrayDowncast.
    Object lists = (@UnknownInitialization @Nullable List<?>[][]) o;
    // :: warning: [cast.unsafe]
    Object lists2 = (@UnknownInitialization @Nullable List<? extends @NonNull Object>[][]) o;
  }

  interface Shared<T> {}

  interface OverwritesQualifier<T> extends Shared<@Nullable T> {}

  interface PreservesQualifier<T> extends Shared<T> {}

  void downcastThroughOverwrittenQualifier(Shared<@Nullable String> s) {
    // Shared<@Nullable T> does not determine the qualifier of T:  s can be an
    // OverwritesQualifier<@Nullable String>.
    // :: warning: [cast.unsafe]
    OverwritesQualifier<@NonNull String> o = (OverwritesQualifier<@NonNull String>) s;
  }

  void downcastThroughPreservedQualifier(Shared<@NonNull String> s) {
    PreservesQualifier<@NonNull String> p = (PreservesQualifier<@NonNull String>) s;
  }

  interface OverwritesNestedQualifier<T> extends Shared<List<@Nullable T>> {}

  interface PreservesNestedQualifier<T> extends Shared<List<T>> {}

  void downcastThroughOverwrittenNestedQualifier(Shared<List<@Nullable String>> s) {
    // Shared<List<@Nullable T>> does not determine the qualifier of T.
    // :: warning: [cast.unsafe]
    OverwritesNestedQualifier<@NonNull String> o = (OverwritesNestedQualifier<@NonNull String>) s;
  }

  void downcastThroughPreservedNestedQualifier(Shared<List<@NonNull String>> s) {
    PreservesNestedQualifier<@NonNull String> p = (PreservesNestedQualifier<@NonNull String>) s;
  }

  interface UpperBoundChild<T> extends Shared<List<? extends T>> {}

  // The subtype check compares the type argument of Shared by structural equality, which compares
  // the erasures of the upper bounds of wildcards, so it compares the qualifier of T.
  void downcastThroughWildcardUpperBound(
      Shared<List<? extends @NonNull String>> s, Shared<List<? extends @Nullable String>> s2) {
    UpperBoundChild<@NonNull String> u = (UpperBoundChild<@NonNull String>) s;
    // :: warning: [cast.unsafe]
    UpperBoundChild<@NonNull String> u2 = (UpperBoundChild<@NonNull String>) s2;
  }

  interface ArrayUpperBoundChild<T> extends Shared<List<? extends T[]>> {}

  // The erasure of an array type retains the qualifiers of its components.
  void downcastThroughArrayWildcardUpperBound(
      Shared<List<? extends @NonNull String[]>> s, Shared<List<? extends @Nullable String[]>> s2) {
    ArrayUpperBoundChild<@NonNull String> a = (ArrayUpperBoundChild<@NonNull String>) s;
    // :: warning: [cast.unsafe]
    ArrayUpperBoundChild<@NonNull String> a2 = (ArrayUpperBoundChild<@NonNull String>) s2;
  }

  // The erasure of the wildcard's upper bound omits the type argument of the inner List.
  void unsafeDowncastThroughErasedArrayWildcardUpperBound(
      Shared<List<? extends List<@Nullable String>[]>> s) {
    ArrayUpperBoundChild<List<@NonNull String>> a =
        // :: warning: [cast.unsafe]
        (ArrayUpperBoundChild<List<@NonNull String>>) s;
  }

  // The erasure of the wildcard's upper bound omits the type argument of the inner List.
  void unsafeDowncastThroughErasedWildcardUpperBound(
      Shared<List<? extends List<@Nullable String>>> s) {
    UpperBoundChild<List<@NonNull String>> u =
        // :: warning: [cast.unsafe]
        (UpperBoundChild<List<@NonNull String>>) s;
  }

  interface ClassUpperBoundChild<T> extends Shared<List<? extends Class<T>>> {}

  // The erasure of the wildcard's upper bound omits T.
  void unsafeDowncastThroughClassInWildcardUpperBound(
      Shared<List<? extends Class<@Nullable String>>> s) {
    ClassUpperBoundChild<@NonNull String> c =
        // :: warning: [cast.unsafe]
        (ClassUpperBoundChild<@NonNull String>) s;
  }

  interface EnclosingUpperBoundChild<T> extends Shared<List<? extends Outer<T>.Inner>> {}

  // The cast check compares the type arguments of the enclosing types within wildcard bounds.
  void downcastThroughEnclosingTypeInWildcardUpperBound(
      Shared<List<? extends Outer<@NonNull String>.Inner>> s,
      Shared<List<? extends Outer<@Nullable String>.Inner>> s2) {
    EnclosingUpperBoundChild<@NonNull String> e = (EnclosingUpperBoundChild<@NonNull String>) s;
    // :: warning: [cast.unsafe]
    EnclosingUpperBoundChild<@NonNull String> e2 = (EnclosingUpperBoundChild<@NonNull String>) s2;
  }

  interface LowerBoundChild<T> extends Shared<List<? super T>> {}

  // Structural equality does not compare the lower bounds of wildcards.
  void unsafeDowncastThroughWildcardLowerBound(Shared<List<? super @Nullable String>> s) {
    // :: warning: [cast.unsafe]
    LowerBoundChild<@NonNull String> l = (LowerBoundChild<@NonNull String>) s;
  }

  // The checker permits this assignment, because structural equality does not compare the lower
  // bounds of wildcards.
  void upcastThroughWildcardLowerBound(LowerBoundChild<@Nullable String> l) {
    Shared<List<? super @NonNull String>> s = l;
  }

  // The type of `s` is identical to the supertype of the cast type, but the cast is unsafe:  as
  // upcastThroughWildcardLowerBound shows, the value of `s` can be a
  // `LowerBoundChild<@Nullable String>`.
  void unsafeDowncastThroughIdenticalWildcardLowerBound(Shared<List<? super @NonNull String>> s) {
    // :: warning: [cast.unsafe]
    LowerBoundChild<@NonNull String> l = (LowerBoundChild<@NonNull String>) s;
  }

  interface SharedPair<A, B> {}

  interface OverwritesAndPreservesQualifier<T> extends SharedPair<@Nullable T, T> {}

  void downcastThroughOverwrittenAndPreservedQualifier(
      SharedPair<@Nullable String, @NonNull String> s,
      SharedPair<@Nullable String, @Nullable String> s2) {
    // The second type argument of SharedPair<@Nullable T, T> determines the qualifier of T.
    OverwritesAndPreservesQualifier<@NonNull String> o =
        (OverwritesAndPreservesQualifier<@NonNull String>) s;
    OverwritesAndPreservesQualifier<@NonNull String> o2 =
        // :: warning: [cast.unsafe]
        (OverwritesAndPreservesQualifier<@NonNull String>) s2;
  }

  static class EnclosingTypeChild<T> extends Outer<T>.Inner {
    EnclosingTypeChild(Outer<T> outer) {
      outer.super();
    }
  }

  void downcastThroughEnclosingType(Outer<@NonNull String>.Inner inner) {
    // The enclosing type Outer<T> of Outer<T>.Inner determines the qualifier of T.
    EnclosingTypeChild<@NonNull String> c = (EnclosingTypeChild<@NonNull String>) inner;
  }

  // The value of `inner` can be an `EnclosingTypeChild<@Nullable String>`.
  void unsafeDowncastThroughEnclosingType(Outer<@Nullable String>.Inner inner) {
    // :: warning: [cast.unsafe]
    EnclosingTypeChild<@NonNull String> c = (EnclosingTypeChild<@NonNull String>) inner;
  }

  static class InvariantOuterOfCovariant<X> {
    @Covariant(0)
    class CovariantInner<Y> {}
  }

  static class BothLevels<T> extends InvariantOuterOfCovariant<T>.CovariantInner<T> {
    BothLevels(InvariantOuterOfCovariant<T> outer) {
      outer.super();
    }
  }

  // The invariant type argument of the enclosing type determines T, so every BothLevels that is an
  // `InvariantOuterOfCovariant<@Nullable String>.CovariantInner<@Nullable String>` is a
  // `BothLevels<@Nullable String>`, even though the covariant type argument of CovariantInner is
  // only an upper bound.
  void covariantDowncastDeterminedByEnclosingTypeArgument(
      InvariantOuterOfCovariant<@Nullable String>.CovariantInner<@Nullable String> inner) {
    BothLevels<@Nullable String> b = (BothLevels<@Nullable String>) inner;
  }

  @Covariant(0)
  static class CovariantOuterOfCovariant<X> {
    @Covariant(0)
    class CovariantInner<Y> {}
  }

  static class BothCovariantLevels<T> extends CovariantOuterOfCovariant<T>.CovariantInner<T> {
    BothCovariantLevels(CovariantOuterOfCovariant<T> outer) {
      outer.super();
    }
  }

  // The type argument of the enclosing type is covariant too, so nothing determines T, and the
  // value of `inner` can be a `BothCovariantLevels<@NonNull String>`.
  void covariantDowncastNotDeterminedByCovariantEnclosingTypeArgument(
      CovariantOuterOfCovariant<@Nullable String>.CovariantInner<@Nullable String> inner) {
    // :: warning: [cast.unsafe]
    BothCovariantLevels<@Nullable String> b = (BothCovariantLevels<@Nullable String>) inner;
  }

  interface SharedEnclosingOnly<T> extends SharedPair<@NonNull String, Outer<T>.Inner> {}

  // The cast check compares the type argument of the enclosing type of a type argument, so
  // Outer<T>.Inner determines T.  The value of `s` can be a
  // `SharedEnclosingOnly<@Nullable String>`.
  void unsafeDowncastThroughEnclosingTypeOfTypeArgument(
      SharedPair<@NonNull String, Outer<@Nullable String>.Inner> s) {
    // :: warning: [cast.unsafe]
    SharedEnclosingOnly<@NonNull String> e = (SharedEnclosingOnly<@NonNull String>) s;
  }

  // Every `SharedEnclosingOnly` that is a
  // `SharedPair<@NonNull String, Outer<@NonNull String>.Inner>` is a
  // `SharedEnclosingOnly<@NonNull String>`.
  void safeDowncastThroughEnclosingTypeOfTypeArgument(
      SharedPair<@NonNull String, Outer<@NonNull String>.Inner> s) {
    SharedEnclosingOnly<@NonNull String> e = (SharedEnclosingOnly<@NonNull String>) s;
  }

  @SuppressWarnings("unchecked")
  void castToDeclarationBounds(@Nullable Object o, Collection<@Nullable String> c) {
    // :: warning: [cast.unsafe]
    Object l = (@Nullable @UnknownInitialization List<@NonNull String>) o;
    Object l2 = (@Nullable @UnknownInitialization List<@Nullable String>) c;
    // :: warning: [cast.unsafe]
    Object l3 = (@Nullable @UnknownInitialization List<@NonNull String>) c;
  }

  void nestedArrayCast(Object[] o, Object[][] oo, @Nullable Object[][] nullableOo) {
    // :: warning: [cast.unsafe]
    Object a = (String[][]) o;
    Object a2 = (String[][]) oo;
    // :: warning: [cast.unsafe]
    Object a3 = (String[][]) nullableOo;
  }

  interface Source<T> {
    @NonNull T[] get();
  }

  // The component type of `source.get()` is a captured type variable whose upper bound is an array.
  void unsafeCapturedArrayBoundDowncast(Source<? extends @Nullable Number[]> source) {
    // :: warning: [cast.unsafe]
    Integer[][] values = (Integer[][]) source.get();
  }

  void safeCapturedArrayBoundDowncast(Source<? extends @NonNull Number[]> source) {
    Integer[][] values = (Integer[][]) source.get();
  }

  @SuppressWarnings("rawtypes")
  static class RawArrayList extends ArrayList {}

  // javac 17 treats a cast to `? extends Object` from a non-Object type as unchecked.
  @SuppressWarnings("unchecked")
  void rawSupertypeCast(RawArrayList r, StringList s) {
    // :: warning: [cast.unsafe]
    Object l = (List<? extends @NonNull Object>) r;
    Object l2 = (List<?>) r;
    Object l3 = (List<? extends @NonNull Object>) s;
  }

  static class RunnableItems<E extends @NonNull Runnable> {
    E[] get() {
      throw new AssertionError();
    }
  }

  // The component type of `box.get()` is a captured type variable whose upper bound is the
  // intersection `T & Runnable`, one of whose bounds is a type variable.  javac reports an
  // unchecked cast.
  @SuppressWarnings("unchecked")
  <T extends @NonNull List<@NonNull String>> void upcastArrayOfCapturedIntersection(
      RunnableItems<? extends T> box) {
    Object a = (@NonNull List<@NonNull String>[]) box.get();
  }

  // The invariant type argument of View2 determines T, because the cast check compares the type
  // argument of Outer within it.
  void typeArgumentWithEnclosingTypeDetermined(
      View2<Outer<@NonNull String>.Inner, Outer<@NonNull String>.Inner> v) {
    Object b = (Both<Outer<@NonNull String>.Inner>) v;
  }

  void unsafeTypeArgumentWithEnclosingType(
      View2<Outer<@NonNull String>.Inner, Outer<@Nullable String>.Inner> v) {
    // :: warning: [cast.unsafe]
    Object b = (Both<Outer<@NonNull String>.Inner>) v;
  }

  interface SharedClassOfInner<T> extends Shared<Class<Outer<T>.Inner>> {}

  // The cast check does not compare the type argument of Outer within a type argument of Class, so
  // nothing determines T.
  void unsafeEnclosingTypeWithinClass(Shared<Class<Outer<@Nullable String>.Inner>> s) {
    // :: warning: [cast.unsafe]
    Object c = (SharedClassOfInner<@NonNull String>) s;
  }
}
