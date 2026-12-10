// Each type argument within an explicit wildcard bound, as in `List<? extends Strict<@Nullable
// String>>`, within an array component type, as in `Strict<@Nullable String>[]`, and within a bound
// of an intersection cast, as in `(Strict<@Nullable String> & Runnable) o`, must be within the
// bounds of its type parameter, as it must be elsewhere.  So must each type argument of an
// enclosing
// type, as in `(Outer<@Nullable String>.Inner) o`.

import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class NestedTypeArgumentBounds {

  static class Strict<T extends Object> {}

  // :: error: [type.argument]
  @Nullable List<? extends Strict<@Nullable String>> extendsField;

  // :: error: [type.argument]
  @Nullable List<? super Strict<@Nullable String>> superField;

  @Nullable List<? extends Strict<@NonNull String>> okExtendsField;

  @Nullable List<? super Strict<@NonNull String>> okSuperField;

  // :: error: [type.argument]
  @Nullable List<? extends List<? extends Strict<@Nullable String>>> nestedField;

  // :: error: [type.argument]
  void extendsParameter(List<? extends Strict<@Nullable String>> l) {}

  // :: error: [type.argument]
  List<? extends Strict<@Nullable String>> extendsReturn() {
    throw new Error();
  }

  void extendsLocal() {
    // :: error: [type.argument]
    List<? extends Strict<@Nullable String>> l = null;
  }

  @SuppressWarnings("unchecked")
  void extendsCast(Object o) {
    // :: error: [type.argument]
    Object l = (List<? extends Strict<@Nullable String>>) o;
    Object ok = (List<? extends Strict<@NonNull String>>) o;
  }

  @SuppressWarnings("unchecked")
  void superCast(Object o) {
    // :: error: [type.argument]
    Object l = (List<? super Strict<@Nullable String>>) o;
  }

  @SuppressWarnings("unchecked")
  void intersectionCast(Object o) {
    // :: error: [type.argument]
    Object i = (Strict<@Nullable String> & Runnable) o;
    Object ok = (Strict<@NonNull String> & Runnable) o;
  }

  // :: error: [type.argument]
  Strict<@Nullable String> @Nullable [] arrayField;

  @Nullable Strict<@NonNull String> @Nullable [] okArrayField;

  @SuppressWarnings("unchecked")
  void arrayCast(Object o) {
    // :: error: [type.argument]
    Object a = (Strict<@Nullable String>[]) o;
  }

  static class Outer<T extends Object> {
    class Inner {}
  }

  @SuppressWarnings("unchecked")
  void innerCast(Object o) {
    // :: error: [type.argument]
    Object i = (Outer<@Nullable String>.Inner) o;
    Object ok = (Outer<@NonNull String>.Inner) o;
  }

  // :: error: [type.argument]
  Outer<@Nullable String>.@Nullable Inner innerField;

  Outer<@NonNull String>.@Nullable Inner okInnerField;

  // :: error: [type.argument]
  Outer<@Nullable String>.Inner @Nullable [] innerArrayField;

  Outer<@NonNull String>.@Nullable Inner @Nullable [] okInnerArrayField;

  interface Fn<T> {
    void apply(T t);
  }

  @SuppressWarnings("nullness:type.argument")
  static <X> List<? extends Comparable<X>> makeComparables() {
    throw new Error();
  }

  @SuppressWarnings("nullness:type.argument")
  static <X> void takeComparablesFn(Fn<List<? extends Comparable<X>>> f) {}

  // The programmer writes no type for `l` or `p`, so the validator issues no error for their
  // inferred types.
  void inferredTypes() {
    var l = makeComparables();
    takeComparablesFn(p -> {});
  }

  // The type parameter of `Comparable` has the upper bound `@NonNull Object`, but the type
  // variable `X` has the upper bound `@Nullable Object`.
  // :: error: [type.argument]
  static <X> void comparableOfNullable(List<? extends Comparable<X>> l) {}

  static <X extends @NonNull Object> void comparableOfNonNull(List<? extends Comparable<X>> l) {}
}
