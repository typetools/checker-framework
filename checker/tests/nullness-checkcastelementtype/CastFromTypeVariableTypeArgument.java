// Downcasts in which a type argument of the expression type is a type variable, but the
// declaration of the class of the cast type fixes the corresponding type argument of its supertype.

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class CastFromTypeVariableTypeArgument {

  static class StringList extends ArrayList<String> {}

  static class NullableStringList extends ArrayList<@Nullable String> {}

  static class StringArrayList extends ArrayList<String[]> {}

  static class ListOfStringList extends ArrayList<List<String>> {}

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
}
