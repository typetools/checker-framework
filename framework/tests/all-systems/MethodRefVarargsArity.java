// Test method references to varargs methods, whose functional interface method is also varargs.
// javac applies such a reference in variable-arity mode only if it is not applicable in
// fixed-arity mode.

public class MethodRefVarargsArity {

  interface VarargsFunc {
    void run(String... args);
  }

  interface TwoArgFunc {
    void run(String first, String second);
  }

  // Applicable only in variable-arity mode:  `first` receives the String[] and `rest` is empty.
  static void consume(Object first, Object... rest) {}

  // Applicable in fixed-arity mode:  `rest` receives the String[].
  static void consumeVarargs(String... rest) {}

  static void consumeArray(String[] rest) {}

  void declaredTargets() {
    VarargsFunc f1 = MethodRefVarargsArity::consume;
    VarargsFunc f2 = MethodRefVarargsArity::consumeVarargs;
    VarargsFunc f3 = MethodRefVarargsArity::consumeArray;
    TwoArgFunc f4 = MethodRefVarargsArity::consume;
    TwoArgFunc f5 = MethodRefVarargsArity::consumeVarargs;
  }
}
