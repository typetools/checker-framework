// The type arguments within an explicit wildcard bound, as in `List<? extends Strict<@Nullable
// String>>`, must be within the bounds of their type parameters, as they must be elsewhere.

import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class WildcardBoundTypeArguments {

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

  // The type parameter of `Comparable` has the upper bound `@NonNull Object`, but the type
  // variable `X` has the upper bound `@Nullable Object`.
  // :: error: [type.argument]
  static <X> void comparableOfNullable(List<? extends Comparable<X>> l) {}

  static <X extends @NonNull Object> void comparableOfNonNull(List<? extends Comparable<X>> l) {}
}
