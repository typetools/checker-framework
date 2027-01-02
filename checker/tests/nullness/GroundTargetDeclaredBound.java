// The target of a lambda or method reference is a functional interface with a `?` or `? extends X`
// type argument.  The ground type argument is the greatest lower bound of the wildcard's bound and
// the declared bound of the type parameter (JLS 9.9), so it has the nested qualifiers of the
// declared bound.

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class GroundTargetDeclaredBound {

  interface ToNullableList<T, R extends List<@Nullable String>> {
    R apply(T t);
  }

  interface ToNonNullList<T, R extends List<@NonNull String>> {
    R apply(T t);
  }

  void unboundedWildcard(List<@Nullable String> nullableList, List<@NonNull String> nonNullList) {
    ToNullableList<String, ?> f1 = (String x) -> nullableList;
    ToNullableList<String, ?> f2 = x -> nullableList;
    // :: error: [return]
    ToNullableList<String, ?> f3 = x -> nonNullList;
    // :: error: [return]
    ToNonNullList<String, ?> f4 = x -> nullableList;
    ToNonNullList<String, ?> f5 = x -> nonNullList;
  }

  void extendsWildcard(List<@Nullable String> nullableList, List<@NonNull String> nonNullList) {
    ToNullableList<String, ? extends Object> f1 = x -> nullableList;
    ToNullableList<String, ? extends Collection<@Nullable String>> f2 = x -> nullableList;
    // :: error: [return]
    ToNullableList<String, ? extends Collection<@Nullable String>> f3 = x -> nonNullList;
  }

  // The primary qualifier of the ground type argument is the greatest lower bound of the primary
  // qualifiers of the two bounds.

  interface ToNullable<R extends @Nullable List<@Nullable String>> {
    R get();
  }

  void primaryQualifier(@Nullable List<@Nullable String> list) {
    ToNullable<? extends @Nullable Object> f1 = () -> list;
    // :: error: [return]
    ToNullable<? extends @NonNull Object> f2 = () -> list;
  }

  static List<@Nullable String> makeNullableList(String s) {
    throw new Error("implementation is irrelevant");
  }

  static List<@NonNull String> makeNonNullList(String s) {
    throw new Error("implementation is irrelevant");
  }

  void methodReference() {
    ToNullableList<String, ?> f1 = GroundTargetDeclaredBound::makeNullableList;
    // :: error: [methodref.return]
    ToNullableList<String, ?> f2 = GroundTargetDeclaredBound::makeNonNullList;
  }

  // The type parameter occurs in a parameter type of the functional method.

  interface ListConsumer<T extends List<@Nullable String>> {
    void accept(T t);
  }

  void parameter() {
    ListConsumer<?> c1 = (List<@Nullable String> list) -> {};
    // :: error: [lambda.param]
    ListConsumer<?> c2 = (List<@NonNull String> list) -> {};
    ListConsumer<?> c3 =
        list -> {
          // :: error: [dereference.of.nullable]
          list.get(0).toString();
        };
  }

  // The ground type argument is an intersection type:  the declared bound is one, or neither the
  // wildcard's bound nor the declared bound is a subtype of the other.

  interface ToIntersection<R extends List<@Nullable String> & Serializable> {
    R get();
  }

  interface SerializableList<E extends @Nullable Object> extends List<E>, Serializable {}

  void intersection(
      SerializableList<@Nullable String> nullableList,
      SerializableList<@NonNull String> nonNullList) {
    ToIntersection<?> f1 = () -> nullableList;
    // :: error: [return]
    ToIntersection<?> f2 = () -> nonNullList;
    ToNullableList<String, ? extends Serializable> f3 = x -> nullableList;
    // :: error: [return]
    ToNullableList<String, ? extends Serializable> f4 = x -> nonNullList;
  }

  // The declared bound refers to a type parameter, so javac's ground type argument is the
  // wildcard's bound.

  interface ToSelfBounded<R extends Comparable<R>> {
    R get();
  }

  void selfBounded(String s) {
    ToSelfBounded<? extends String> f = () -> s;
  }

  // The declared bound is a type parameter whose type argument is a wildcard.

  interface TypeVariableBound<T, R extends T> {
    void accept(T t, R r);
  }

  void typeVariableBound() {
    TypeVariableBound<? extends CharSequence, ? extends CharSequence> f =
        (String t, String r) -> {};
  }

  // Both the wildcard's bound and the declared bound are intersection types.

  interface I1 {
    void i1();
  }

  interface I2 {}

  interface A1 {
    void a1();
  }

  interface A2 {}

  abstract static class X implements A1, A2 {}

  abstract static class Y implements A1, A2 {}

  interface IntersectionConsumer<R extends I1 & I2> {
    void accept(R r);
  }

  static class Box<T> {
    Box(T t) {}

    void consume(IntersectionConsumer<? extends T> consumer) {}
  }

  static <T> Box<T> makeBox(T t) {
    return new Box<>(t);
  }

  void twoIntersections(boolean b, X x, Y y) {
    var box = makeBox(b ? x : y);
    box.consume(r -> {
      r.i1();
      r.a1();
    });
  }
}
