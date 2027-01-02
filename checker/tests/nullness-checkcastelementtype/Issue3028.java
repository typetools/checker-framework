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

  interface EnclosingOnly<T> extends SharedPair<@NonNull String, Outer<T>.Inner> {}

  // The subtype check does not compare the type argument of the enclosing type of a type argument,
  // so Outer<T>.Inner does not determine T.  The value of `s` can be an
  // `EnclosingOnly<@Nullable String>`.
  void unsafeDowncastThroughEnclosingTypeOfTypeArgument(
      SharedPair<@NonNull String, Outer<@Nullable String>.Inner> s) {
    // :: warning: [cast.unsafe]
    EnclosingOnly<@NonNull String> e = (EnclosingOnly<@NonNull String>) s;
  }

  // TODO: This warning is a false positive.  Every `EnclosingOnly` that is a
  // `SharedPair<@NonNull String, Outer<@NonNull String>.Inner>` is an
  // `EnclosingOnly<@NonNull String>`, but the subtype check does not compare the type argument of
  // `Outer`, so the checker cannot distinguish this cast from the unsafe cast above.
  void safeDowncastThroughEnclosingTypeOfTypeArgument(
      SharedPair<@NonNull String, Outer<@NonNull String>.Inner> s) {
    // :: warning: [cast.unsafe]
    EnclosingOnly<@NonNull String> e = (EnclosingOnly<@NonNull String>) s;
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
}
