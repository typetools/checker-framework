// An EQUAL bound that comes from a use of an inference variable that ignores annotations relates
// only Java types, so its primary annotations must not become those of the variable.
//
// In `passNullable(mkPair(), nn)`, the constraint `@Nullable T = U` gives T an EQUAL bound that
// is a use of U that ignores annotations.  The argument `nn` gives T the bound
// `T = @NonNull String`.  Together, they give U the bound `U = String`, whose primary
// annotations must be ignored:  U is `@Nullable String`, because of the constraint
// `@Nullable T = U`.
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class EqualBoundFromIgnoringUse {
  interface Box<E extends @Nullable Object> {}

  interface Pair<A extends @Nullable Object, B extends @Nullable Object> {}

  static <U extends @Nullable Object> Box<U> mk() {
    throw new RuntimeException();
  }

  static <U extends @Nullable Object> Pair<U, U> mkPair() {
    throw new RuntimeException();
  }

  static <U extends @Nullable Object> Pair<U, Box<U>> mkNested() {
    throw new RuntimeException();
  }

  static <U extends @Nullable Object, V extends U> Pair<U, V> mkDependent() {
    throw new RuntimeException();
  }

  // The type W of the result shows which qualifier inference chose for U.

  static <T extends @Nullable Object, W extends @Nullable Object> W passNullable(
      Pair<@Nullable T, W> p, Box<T> b) {
    throw new RuntimeException();
  }

  static <T extends @Nullable Object, W extends @Nullable Object> W passNullableLast(
      Box<T> b, Pair<@Nullable T, W> p) {
    throw new RuntimeException();
  }

  static <T extends @Nullable Object, W extends @Nullable Object> W passNonNull(
      Pair<@NonNull T, W> p, Box<T> b) {
    throw new RuntimeException();
  }

  static <T extends @Nullable Object, S extends @Nullable Object> S twoVariables(
      Box<@Nullable T> a, Box<@NonNull S> c, Box<S> d, Box<T> b) {
    throw new RuntimeException();
  }

  void declaredTypes(
      Box<@NonNull String> nn,
      Box<@Nullable String> nble,
      Box<Box<@Nullable String>> nested,
      Box<@Nullable String[]> arr) {
    // :: error: [dereference.of.nullable]
    passNullable(mkPair(), nn).toString();
    // :: error: [dereference.of.nullable]
    passNullable(mkPair(), nble).toString();
    // :: error: [dereference.of.nullable]
    passNullableLast(nn, mkPair()).toString();
    passNonNull(mkPair(), nn).toString();
    passNonNull(mkPair(), nble).toString();

    Box<@NonNull String> r1 = passNonNull(mkNested(), nble);
    // :: error: [assignment] :: error: [type.arguments.not.inferred]
    Box<@Nullable String> r2 = passNonNull(mkNested(), nble);
    // :: error: [assignment] :: error: [type.arguments.not.inferred]
    Box<@NonNull String> r3 = passNullable(mkNested(), nn);
    Box<@Nullable String> r4 = passNullable(mkNested(), nn);

    // Only the primary annotations are ignored, not those of type arguments or component types.
    Box<Box<@Nullable String>> r5 = passNonNull(mkNested(), nested);
    // :: error: [assignment] :: error: [type.arguments.not.inferred]
    Box<Box<@NonNull String>> r6 = passNonNull(mkNested(), nested);
    Box<@Nullable String[]> r7 = passNonNull(mkNested(), arr);

    passNonNull(mkDependent(), nble).toString();
    // :: error: [dereference.of.nullable]
    passNullable(mkDependent(), nn).toString();

    // :: error: [dereference.of.nullable]
    twoVariables(mk(), mk(), nble, nn).toString();
    twoVariables(mk(), mk(), nn, nble).toString();
  }

  <B extends @Nullable Object> void typeVariables(
      Box<B> b, Box<@Nullable B> nble, Box<@NonNull B> nn) {
    // :: error: [dereference.of.nullable]
    passNullable(mkPair(), nn).toString();
    passNonNull(mkPair(), nble).toString();
    passNonNull(mkPair(), b).toString();
    Box<@NonNull B> r1 = passNonNull(mkNested(), b);
    Box<@Nullable B> r2 = passNullable(mkNested(), b);
  }
}
