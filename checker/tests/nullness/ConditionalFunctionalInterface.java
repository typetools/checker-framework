// Each operand of a conditional expression that is a lambda or a method reference is checked
// against the target type of the conditional expression.

import java.util.function.Consumer;
import java.util.function.Supplier;
import org.checkerframework.checker.nullness.qual.Nullable;

public class ConditionalFunctionalInterface {

  static @Nullable String nullable() {
    return null;
  }

  static String nonNull() {
    return "";
  }

  static void acceptNonNull(String s) {}

  static void acceptNullable(@Nullable String s) {}

  static void takesNullableSupplier(Supplier<@Nullable String> s) {}

  static void takesNonNullSupplier(Supplier<String> s) {}

  static void takesNullableConsumer(Consumer<@Nullable String> c) {}

  static <T> void takesGenericConsumer(T t, Consumer<T> c) {}

  ConditionalFunctionalInterface() {}

  ConditionalFunctionalInterface(Consumer<@Nullable String> c) {}

  interface NullableStringConsumer extends Consumer<@Nullable String> {}

  void correctAssignment(
      boolean b1, boolean b2, Consumer<@Nullable String> consumer, NullableStringConsumer sub) {
    Supplier<@Nullable String> s1 =
        b1 ? ConditionalFunctionalInterface::nullable : ConditionalFunctionalInterface::nonNull;
    Supplier<@Nullable String> s2 = b1 ? () -> null : () -> "";
    Consumer<@Nullable String> c1 = b1 ? ConditionalFunctionalInterface::acceptNullable : consumer;
    Consumer<@Nullable String> c2 = b1 ? sub : ConditionalFunctionalInterface::acceptNullable;
    Consumer<@Nullable String> c3 =
        b1
            ? ConditionalFunctionalInterface::acceptNullable
            : (b2 ? x -> {} : (ConditionalFunctionalInterface::acceptNullable));
    c1 = b1 ? x -> {} : consumer;
  }

  void correctArgument(
      boolean b1, boolean b2, @Nullable String s, Consumer<@Nullable String> consumer) {
    takesNullableSupplier(
        b1 ? ConditionalFunctionalInterface::nullable : ConditionalFunctionalInterface::nonNull);
    takesNullableSupplier(b1 ? () -> null : () -> "");
    takesNullableConsumer(b1 ? ConditionalFunctionalInterface::acceptNullable : x -> {});
    takesNullableConsumer((b1 ? ConditionalFunctionalInterface::acceptNullable : consumer));
    takesNullableConsumer(
        b1 ? x -> {} : (b2 ? consumer : ConditionalFunctionalInterface::acceptNullable));
    takesGenericConsumer(s, b1 ? ConditionalFunctionalInterface::acceptNullable : x -> {});
    new ConditionalFunctionalInterface(
        b1 ? ConditionalFunctionalInterface::acceptNullable : x -> {});
  }

  Supplier<@Nullable String> correctReturn(boolean b) {
    return b ? ConditionalFunctionalInterface::nullable : () -> null;
  }

  Consumer<@Nullable String> correctReturnConsumer(boolean b) {
    return b ? ConditionalFunctionalInterface::acceptNullable : x -> {};
  }

  void incorrectAssignment(boolean b, Consumer<@Nullable String> consumer) {
    // :: error: [methodref.return]
    Supplier<String> s1 = b ? ConditionalFunctionalInterface::nullable : () -> "";
    // :: error: [return]
    Supplier<String> s2 = b ? () -> null : () -> "";
    // :: error: [methodref.param]
    Consumer<@Nullable String> c1 = b ? ConditionalFunctionalInterface::acceptNonNull : consumer;
    // :: error: [methodref.param]
    Consumer<@Nullable String> c2 = b ? ConditionalFunctionalInterface::acceptNonNull : x -> {};
    // :: error: [dereference.of.nullable]
    Consumer<@Nullable String> c3 = b ? x -> x.length() : x -> {};
  }

  void incorrectArgument(boolean b, Consumer<String> nonNullConsumer) {
    // :: error: [methodref.return]
    takesNonNullSupplier(b ? ConditionalFunctionalInterface::nullable : () -> "");
    // :: error: [methodref.param]
    takesNullableConsumer(b ? ConditionalFunctionalInterface::acceptNonNull : x -> {});
    // :: error: [dereference.of.nullable]
    takesNullableConsumer(b ? x -> x.length() : x -> {});
    // :: error: [argument]
    takesNullableConsumer(b ? nonNullConsumer : x -> {});
  }

  Supplier<String> incorrectReturn(boolean b) {
    // :: error: [methodref.return]
    return b ? ConditionalFunctionalInterface::nullable : () -> "";
  }

  Consumer<@Nullable String> incorrectReturnConsumer(boolean b) {
    // :: error: [methodref.param]
    return b ? ConditionalFunctionalInterface::acceptNonNull : x -> {};
  }
}
