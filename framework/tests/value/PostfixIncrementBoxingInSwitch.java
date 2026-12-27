// @below-java17-jdk-skip-test

import org.checkerframework.common.value.qual.IntVal;

// Boxing the result of a postfix increment that is the result of a switch expression follows the
// increment, so an Error thrown by the boxing leaves the variable incremented.
public class PostfixIncrementBoxingInSwitch {
  void switchResult(int n) {
    int i = 0;
    try {
      Object o =
          switch (n) {
            default -> i++;
          };
    } catch (Error e) {
      @IntVal(1) int j = i;
    }
  }
}
