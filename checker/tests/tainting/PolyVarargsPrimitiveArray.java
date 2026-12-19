import org.checkerframework.checker.tainting.qual.*;

// int[] is not a subtype of Object[], so javac passes an int[] argument to an Object... parameter
// as one element of the varargs array:  it applies the method in variable-arity mode.
public class PolyVarargsPrimitiveArray {

  static @PolyTainted Object first(@PolyTainted Object... a) {
    return a[0];
  }

  static void acceptUntainted(@Untainted Object... a) {}

  void taintedArray(@Untainted int @Tainted [] x) {
    // :: error: [assignment]
    @Untainted Object o = first(x);
  }

  void untaintedArray(@Tainted int @Untainted [] x) {
    @Untainted Object o = first(x);
  }

  void passTaintedArray(@Untainted int @Tainted [] x) {
    // :: error: [argument]
    acceptUntainted(x);
  }

  void passUntaintedArray(@Tainted int @Untainted [] x) {
    acceptUntainted(x);
  }
}
