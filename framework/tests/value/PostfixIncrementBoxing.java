import org.checkerframework.common.value.qual.IntVal;

// Boxing the result of a postfix increment or decrement follows the increment or decrement, so an
// Error thrown by the boxing leaves the variable incremented or decremented.  The boxed value is
// the
// value before the increment or decrement.
public class PostfixIncrementBoxing {
  void boxedInVariableInitializer() {
    int i = 0;
    try {
      @IntVal(0) Integer o = i++;
    } catch (Error e) {
      @IntVal(1) int j = i;
    }
  }

  void decrementBoxedInVariableInitializer() {
    int i = 0;
    try {
      @IntVal(0) Integer o = i--;
    } catch (Error e) {
      @IntVal(-1) int j = i;
    }
  }

  void boxedAsMethodArgument() {
    int i = 0;
    try {
      take(i++);
    } catch (Error e) {
      @IntVal(1) int j = i;
    }
  }

  Object boxedInReturn() {
    int i = 0;
    try {
      return i++;
    } catch (Error e) {
      @IntVal(1) int j = i;
      return null;
    }
  }

  void take(Object o) {}
}
