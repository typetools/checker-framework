// Test method references to varargs methods, whose functional interface method is also varargs.
// javac applies such a reference in variable-arity mode only if it is not applicable in
// fixed-arity mode.

import java.io.Serializable;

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

  static <T extends VarargsFunc & Serializable> void takeIntersection(T t) {}

  void declaredTargets() {
    VarargsFunc f1 = MethodRefVarargsArity::consume;
    VarargsFunc f2 = MethodRefVarargsArity::consumeVarargs;
    VarargsFunc f3 = MethodRefVarargsArity::consumeArray;
    TwoArgFunc f4 = MethodRefVarargsArity::consume;
    TwoArgFunc f5 = MethodRefVarargsArity::consumeVarargs;
  }

  void intersectionTargets() {
    takeIntersection(MethodRefVarargsArity::consume);
    takeIntersection(MethodRefVarargsArity::consumeVarargs);
    Object f1 = (VarargsFunc & Serializable) MethodRefVarargsArity::consume;
  }

  // The functional interface methods of unbound references:  the first parameter is the receiver.

  interface UnboundVarargsFunc {
    void run(MethodRefVarargsArity receiver, String... args);
  }

  interface UnboundTwoArgFunc {
    void run(MethodRefVarargsArity receiver, String first, String second);
  }

  void consumeVarargsInstance(String... rest) {}

  void consumeArrayInstance(String[] rest) {}

  void unboundTargets() {
    UnboundVarargsFunc f1 = MethodRefVarargsArity::consumeVarargsInstance;
    UnboundVarargsFunc f2 = MethodRefVarargsArity::consumeArrayInstance;
    UnboundTwoArgFunc f3 = MethodRefVarargsArity::consumeVarargsInstance;
  }
}
