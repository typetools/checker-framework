// Downcasts in which a type argument of the expression type is a type variable or a wildcard, but
// the corresponding type argument of the supertype of the cast type is neither.

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class CastFromTypeVariableTypeArgument {

  static class StringList extends ArrayList<String> {}

  static class NullableStringList extends ArrayList<@Nullable String> {}

  static class StringArrayList extends ArrayList<String[]> {}

  static class NullableStringArrayList extends ArrayList<@Nullable String[]> {}

  static class ListOfStringList extends ArrayList<List<String>> {}

  static class ListOfNullableStringList extends ArrayList<List<@Nullable String>> {}

  // The supertype nests the type parameter inside a type argument.
  static class ListOfList<T> extends ArrayList<List<T>> {}

  static class ListOfMap<T> extends ArrayList<Map<T, String>> {}

  // The supertype mentions the class itself.
  abstract static class SelfComparable<T> implements Comparable<SelfComparable<T>> {}

  <T extends Comparable<T>> void selfBoundedTypeVariable(T a) {
    Integer i = (Integer) a;
  }

  <T extends Comparable<? super T>> void superWildcardBoundedTypeVariable(T a) {
    Integer i = (Integer) a;
  }

  <T extends Number & Comparable<T>> void intersectionBoundedTypeVariable(T a) {
    Integer i = (Integer) a;
  }

  <T extends @NonNull Object> void typeVariable(Comparable<T> c) {
    Integer i = (Integer) c;
  }

  <T extends @NonNull Object> void superWildcard(Comparable<? super T> c) {
    Integer i = (Integer) c;
  }

  <T extends @NonNull Object> void array(Comparable<T>[] a) {
    Integer[] i = (Integer[]) a;
  }

  <E> void collection(Collection<E> c) {
    StringList l = (StringList) c;
  }

  <E> void extendsWildcard(Collection<? extends E> c) {
    StringList l = (StringList) c;
  }

  <E> void typeVariableForArray(Collection<E> c) {
    StringArrayList l = (StringArrayList) c;
  }

  <E> void nestedTypeVariableInWildcard(Collection<? extends List<E>> c) {
    ListOfStringList l = (ListOfStringList) c;
  }

  <E> void wildcardOfCastType(Collection<E> c) {
    // :: warning: [cast.unsafe]
    ArrayList<? extends @NonNull Object> l1 = (ArrayList<? extends @NonNull Object>) c;
    ArrayList<? extends @Nullable Object> l2 = (ArrayList<? extends @Nullable Object>) c;
  }

  <E> void nullableTypeVariableUse(Collection<@Nullable E> c) {
    // :: warning: [cast.unsafe]
    StringList l1 = (StringList) c;
    NullableStringList l2 = (NullableStringList) c;
  }

  <E extends @NonNull Object> void nonNullTypeVariable(Collection<E> c) {
    StringList l1 = (StringList) c;
    // :: warning: [cast.unsafe]
    NullableStringList l2 = (NullableStringList) c;
  }

  <E> void nonNullExtendsWildcard(Collection<? extends @NonNull E> c) {
    StringList l1 = (StringList) c;
    // :: warning: [cast.unsafe]
    NullableStringList l2 = (NullableStringList) c;
  }

  <E> void nullableSuperWildcard(Collection<? super @Nullable E> c) {
    // :: warning: [cast.unsafe]
    StringList l1 = (StringList) c;
    NullableStringList l2 = (NullableStringList) c;
  }

  <T extends Comparable<T>> void arrayOfSelfBoundedTypeVariable(T[] a) {
    Integer[] i = (Integer[]) a;
  }

  <T extends Comparable<? super T>> void arrayOfSuperWildcardBoundedTypeVariable(T[] a) {
    Integer[] i = (Integer[]) a;
  }

  <T extends Number & Comparable<T>> void arrayOfIntersectionBoundedTypeVariable(T[] a) {
    Integer[] i = (Integer[]) a;
  }

  <T extends Serializable & Comparable<T>> void arrayOfSecondBoundTypeVariable(T[] a) {
    String[] s = (String[]) a;
  }

  <E, T extends Collection<E>> void arrayOfCollection(T[] a) {
    StringList[] l = (StringList[]) a;
  }

  <E, T extends Collection<@Nullable E>> void arrayOfNullableTypeVariableUse(T[] a) {
    // :: warning: [cast.unsafe]
    StringList[] l1 = (StringList[]) a;
    NullableStringList[] l2 = (NullableStringList[]) a;
  }

  // The declaration of the cast class fixes a type argument that has nested qualifiers.

  void nestedInWildcard(Collection<? extends List<@Nullable String>> c) {
    // :: warning: [cast.unsafe]
    ListOfStringList l1 = (ListOfStringList) c;
    ListOfNullableStringList l2 = (ListOfNullableStringList) c;
  }

  <E extends List<@Nullable String>> void nestedInTypeVariable(Collection<E> c) {
    // :: warning: [cast.unsafe]
    ListOfStringList l1 = (ListOfStringList) c;
    ListOfNullableStringList l2 = (ListOfNullableStringList) c;
  }

  <E extends List<@Nullable String>, F extends E> void nestedInTypeVariableBound(Collection<F> c) {
    // :: warning: [cast.unsafe]
    ListOfStringList l1 = (ListOfStringList) c;
    ListOfNullableStringList l2 = (ListOfNullableStringList) c;
  }

  void nestedInSuperWildcard(Collection<? super ArrayList<@Nullable String>> c) {
    // :: warning: [cast.unsafe]
    ListOfStringList l1 = (ListOfStringList) c;
    ListOfNullableStringList l2 = (ListOfNullableStringList) c;
  }

  void nestedArray(Collection<? extends String[]> c) {
    StringArrayList l1 = (StringArrayList) c;
    // :: warning: [cast.unsafe]
    NullableStringArrayList l2 = (NullableStringArrayList) c;
  }

  // Arrays are covariant, so a StringArrayList is a Collection<? extends @Nullable String[]>.
  void nestedNullableArray(Collection<? extends @Nullable String[]> c) {
    StringArrayList l1 = (StringArrayList) c;
    NullableStringArrayList l2 = (NullableStringArrayList) c;
  }

  // The type argument that is written in the cast determines a nested type argument.  For more such
  // tests, see ../tainting-checkcastelementtype/CastWrittenTypeArgument.java.

  void writtenFromUnboundedWildcard(Collection<?> c) {
    // :: warning: [cast.unsafe]
    ListOfList<? extends @NonNull Object> l1 = (ListOfList<? extends @NonNull Object>) c;
    ListOfList<?> l2 = (ListOfList<?>) c;
  }

  <E> void writtenFromTypeVariable(Collection<E> c) {
    // :: warning: [cast.unsafe]
    ListOfList<? extends @NonNull Object> l1 = (ListOfList<? extends @NonNull Object>) c;
    ListOfList<?> l2 = (ListOfList<?>) c;
  }

  void writtenFromArray(Collection<?>[] c) {
    // :: warning: [cast.unsafe]
    ListOfList<? extends @NonNull Object>[] l1 = (ListOfList<? extends @NonNull Object>[]) c;
    ListOfList<?>[] l2 = (ListOfList<?>[]) c;
  }

  <E extends Comparable<E>> void writtenFromSelfBounded(Comparable<E> c, E e) {
    // :: warning: [cast.unsafe]
    SelfComparable<? extends @NonNull Object> s1 = (SelfComparable<? extends @NonNull Object>) c;
    SelfComparable<?> s2 = (SelfComparable<?>) c;
    // :: warning: [cast.unsafe]
    SelfComparable<? extends @NonNull Object> s3 = (SelfComparable<? extends @NonNull Object>) e;
    SelfComparable<?> s4 = (SelfComparable<?>) e;
  }

  <E extends Comparable<E>, F extends E> void writtenFromSelfBoundedBound(Comparable<F> c) {
    // :: warning: [cast.unsafe]
    SelfComparable<? extends @NonNull Object> s1 = (SelfComparable<? extends @NonNull Object>) c;
    SelfComparable<?> s2 = (SelfComparable<?>) c;
  }

  void writtenAndFixed(Collection<?> c) {
    // :: warning: [cast.unsafe]
    ListOfMap<? extends @NonNull Object> l1 = (ListOfMap<? extends @NonNull Object>) c;
    ListOfMap<?> l2 = (ListOfMap<?>) c;
  }

  // By default, the type arguments of a raw type are ignored.

  @SuppressWarnings("rawtypes")
  void raw(Collection c, Collection[] a) {
    StringList l1 = (StringList) c;
    NullableStringList l2 = (NullableStringList) c;
    StringList[] l3 = (StringList[]) a;
    NullableStringList[] l4 = (NullableStringList[]) a;
  }
}
