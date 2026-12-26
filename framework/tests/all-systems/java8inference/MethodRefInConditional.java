// Test case for type argument inference of a generic method reference that is within a conditional,
// parenthesized, or switch expression that is an argument of a generic method call.
// The target type of the method reference mentions the inference variables of the outer call.

import java.util.List;
import java.util.function.Consumer;

public class MethodRefInConditional {

  static <T> void each(List<T> list, Consumer<T> consumer) {}

  static <N extends Number> void first(N n) {}

  static <N extends Number> void second(N n) {}

  static void conditional(List<Integer> list, boolean flag) {
    each(list, flag ? MethodRefInConditional::first : MethodRefInConditional::second);
  }

  static void parenthesized(List<Integer> list) {
    each(list, (MethodRefInConditional::first));
  }

  static void switchExpression(List<Integer> list, int i) {
    each(
        list,
        switch (i) {
          case 0 -> MethodRefInConditional::first;
          default -> {
            yield MethodRefInConditional::second;
          }
        });
  }
}
