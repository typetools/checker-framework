// @below-java17-jdk-skip-test

// Each result expression of a switch expression is checked against the target type of the switch
// expression.

import java.util.function.Consumer;
import java.util.function.Supplier;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;

public class SwitchExpressionTarget {

  static @Nullable String nullable() {
    return null;
  }

  static void acceptNonNull(String s) {}

  static void acceptNullable(@Nullable String s) {}

  static void takesNullableConsumer(Consumer<@Nullable String> c) {}

  static void takesNonNullSupplier(Supplier<String> s) {}

  static void takesNonNullVarargs(String... strings) {}

  void correct(int i, boolean b, Consumer<@Nullable String> consumer) {
    takesNullableConsumer(
        switch (i) {
          case 0 -> SwitchExpressionTarget::acceptNullable;
          case 1 -> x -> {};
          case 2 -> consumer;
          case 3 -> throw new Error();
          case 4 -> b ? SwitchExpressionTarget::acceptNullable : consumer;
          case 5 ->
              switch (i) {
                default -> SwitchExpressionTarget::acceptNullable;
              };
          default -> {
            yield (SwitchExpressionTarget::acceptNullable);
          }
        });
    takesNullableConsumer(
        switch (i) {
          case 0:
            yield consumer;
          default:
            yield SwitchExpressionTarget::acceptNullable;
        });
    takesNullableConsumer(
        b
            ? switch (i) {
              default -> SwitchExpressionTarget::acceptNullable;
            }
            : x -> {});
    Consumer<@Nullable String> c =
        switch (i) {
          case 0 -> SwitchExpressionTarget::acceptNullable;
          default -> x -> {};
        };
  }

  Consumer<@Nullable String> correctReturn(int i) {
    return switch (i) {
      case 0 -> SwitchExpressionTarget::acceptNullable;
      default -> x -> {};
    };
  }

  void incorrect(int i, Consumer<String> nonNullConsumer) {
    takesNullableConsumer(
        switch (i) {
          // :: error: [methodref.param]
          case 0 -> SwitchExpressionTarget::acceptNonNull;
          // :: error: [dereference.of.nullable]
          case 1 -> x -> x.length();
          // :: error: [argument]
          case 2 -> nonNullConsumer;
          default -> x -> {};
        });
    takesNonNullSupplier(
        switch (i) {
          // :: error: [methodref.return]
          case 0 -> SwitchExpressionTarget::nullable;
          default -> () -> "";
        });
  }

  // The result expressions are not lambdas or method references.

  String incorrectReturn(int i, @Nullable String s) {
    return switch (i) {
      // :: error: [return]
      case 0 -> s;
      default -> "";
    };
  }

  void incorrectLambdaBody(int i, @Nullable String s) {
    Supplier<String> supplier =
        () ->
            switch (i) {
              // :: error: [return]
              case 0 -> s;
              default -> "";
            };
  }

  void incorrectVarargs(int i, @Nullable String s) {
    takesNonNullVarargs(
        "",
        switch (i) {
          // :: error: [argument]
          case 0 -> s;
          default -> "";
        });
  }

  void incorrectArrayElement(int i, @Nullable String s) {
    // :: error: [assignment]
    String[] a = {
      switch (i) {
        // :: error: [array.initializer]
        case 0 -> s;
        default -> "";
      }
    };
  }

  // `@PolyNull` in the return type is replaced separately for each result expression.

  @PolyNull String polyNullReturn(int i, @PolyNull String arg, @Nullable String other) {
    return switch (i) {
      case 0 -> {
        if (arg == null) {
          yield null;
        } else {
          yield "";
        }
      }
      default -> {
        if (arg == null) {
          yield other;
        } else {
          // :: error: [return]
          yield other;
        }
      }
    };
  }

  // The switch expression is a standalone expression.

  int standaloneReceiver(int i, @Nullable String s) {
    // :: error: [dereference.of.nullable]
    return (switch (i) {
          case 0 -> s;
          default -> "";
        })
        .length();
  }
}
