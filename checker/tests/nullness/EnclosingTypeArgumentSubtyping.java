// Test that subtyping compares the type arguments of enclosing types.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class EnclosingTypeArgumentSubtyping {

  static class Outer<T> {
    class Inner {}

    class Middle<U> {
      class Innermost {}
    }
  }

  void assign(Outer<@Nullable String>.Inner nble, Outer<@NonNull String>.Inner nonnull) {
    // :: error: (assignment)
    Outer<@NonNull String>.Inner a = nble;
    // :: error: (assignment)
    Outer<@Nullable String>.Inner b = nonnull;
    Outer<@Nullable String>.Inner c = nble;
    Outer<@NonNull String>.Inner d = nonnull;
    Outer<? extends @Nullable String>.Inner e = nonnull;
    Outer<? extends @Nullable String>.Inner f = nble;
    // :: error: (assignment)
    Outer<? extends @NonNull String>.Inner g = nble;
  }

  void assignTwoLevels(
      Outer<@Nullable String>.Middle<@NonNull String>.Innermost nbleOuter,
      Outer<@NonNull String>.Middle<@Nullable String>.Innermost nbleMiddle) {
    // :: error: (assignment)
    Outer<@NonNull String>.Middle<@NonNull String>.Innermost a = nbleOuter;
    // :: error: (assignment)
    Outer<@NonNull String>.Middle<@NonNull String>.Innermost b = nbleMiddle;
    Outer<@Nullable String>.Middle<@NonNull String>.Innermost c = nbleOuter;
    Outer<@NonNull String>.Middle<@Nullable String>.Innermost d = nbleMiddle;
  }

  // Within the body of `Generic`, `Member` denotes `Generic<T>.Member`, whose enclosing type
  // `Generic<T>` is not written.  T has the bound written in its declaration in every such type.
  class Generic<T extends @Nullable Object> {
    class Member {}

    Member field;

    Generic(Member param) {
      field = param;
    }

    Member get() {
      return field;
    }

    void use(Member param, java.util.List<Member> list) {
      field = param;
      param = field;
      Member local = field;
      field = local;
      field = list.get(0);
      Generic<T>.Member written = param;
      param = written;
    }
  }

  static class Parent<U> {
    class Inner {}

    class GenericInner<V> {}
  }

  // Within the body of `ListChild`, `Inner` denotes `Parent<java.util.List<T>>.Inner`.  T has the
  // bound written in its declaration even though it is nested within a type argument.
  static class ListChild<T extends @Nullable Object> extends Parent<java.util.List<T>> {
    void use(
        Parent<java.util.List<T>>.Inner written,
        Parent<java.util.List<T>>.GenericInner<String> writtenGeneric) {
      Inner implicit = written;
      written = implicit;
      GenericInner<String> implicitGeneric = writtenGeneric;
      writtenGeneric = implicitGeneric;
    }

    Inner identity(Inner param) {
      Inner local = param;
      return local;
    }
  }

  static class ArrayChild<T extends @Nullable Object> extends Parent<java.util.List<T[]>> {
    void use(Parent<java.util.List<T[]>>.Inner written) {
      Inner implicit = written;
      written = implicit;
    }
  }

  static class WildcardChild<T extends @Nullable Object>
      extends Parent<java.util.List<? extends java.util.List<T>>> {
    void use(Parent<java.util.List<? extends java.util.List<T>>>.Inner written) {
      Inner implicit = written;
      written = implicit;
    }
  }

  static class NullableParent<T extends @Nullable Object> {
    class Inner {}
  }

  // The bound of U is an inner class that `BoundChild` inherits.  Its enclosing type is
  // `NullableParent<@Nullable String>`.
  static class BoundChild<
          S extends @Nullable Object, U extends BoundChild<@Nullable String, U>.Inner>
      extends NullableParent<S> {
    void use(U u) {
      BoundChild<@Nullable String, U>.Inner a = u;
      NullableParent<@Nullable String>.Inner b = u;
      // :: error: (assignment)
      NullableParent<@NonNull String>.Inner c = u;
    }
  }

  void takeNonNull(Outer<@NonNull String>.Inner inner) {}

  void pass(Outer<@Nullable String>.Inner nble) {
    // :: error: (argument)
    takeNonNull(nble);
  }

  Outer<@NonNull String>.Inner returnNullable(Outer<@Nullable String>.Inner nble) {
    // :: error: (return)
    return nble;
  }
}
