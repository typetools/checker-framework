import org.checkerframework.common.value.qual.IntVal;

// Boxing the result of a postfix increment follows the increment, so an Error thrown by the boxing
// leaves the variable incremented.
public class PostfixIncrementBoxing {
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

  void initializer() {
    int i = 0;
    try {
      Object o = i++;
    } catch (Error e) {
      @IntVal(1) int j = i;
    }
  }
}
