// A type-pattern case label refines a @Nullable selector to @NonNull.

import org.checkerframework.checker.nullness.qual.Nullable;

public class SwitchNullableSelectorTypePattern {

  String switchExpression(@Nullable Object o) {
    return switch (o) {
      case String s -> o.toString();
      case null -> "null";
      default -> "other";
    };
  }

  void switchStatement(@Nullable Object o) {
    switch (o) {
      case String s:
        o.toString();
        s.toString();
        break;
      case null:
        break;
      default:
        break;
    }
  }
}
