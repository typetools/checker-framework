import org.checkerframework.common.value.qual.IntVal;

// Boxing the result of a postfix increment or decrement follows the increment or decrement, so an
// Error thrown by the boxing leaves the variable incremented or decremented.  The boxed value is
// the value before the increment or decrement.
// Each catch block also expects an error, so that a test fails if the catch block becomes
// unreachable (for example, because there is no boxing call that can throw an Error), in which case
// the checker does not check the catch block.
public class PostfixIncrementBoxing {
  void boxedInVariableInitializer() {
    int i = 0;
    try {
      @IntVal(0) Integer o = i++;
    } catch (Error e) {
      @IntVal(1) int j = i;
      // :: error: [assignment]
      @IntVal(0) int k = i;
    }
  }

  void decrementBoxedInVariableInitializer() {
    int i = 0;
    try {
      @IntVal(0) Integer o = i--;
    } catch (Error e) {
      @IntVal(-1) int j = i;
      // :: error: [assignment]
      @IntVal(0) int k = i;
    }
  }

  void boxedAsMethodArgument() {
    int i = 0;
    try {
      take(i++);
    } catch (Error e) {
      @IntVal(1) int j = i;
      // :: error: [assignment]
      @IntVal(0) int k = i;
    }
  }

  Object boxedInReturn() {
    int i = 0;
    try {
      return i++;
    } catch (Error e) {
      @IntVal(1) int j = i;
      // :: error: [assignment]
      @IntVal(0) int k = i;
      return null;
    }
  }

  void take(Object o) {}
}
