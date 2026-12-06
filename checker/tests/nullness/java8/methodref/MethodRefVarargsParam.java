// Test the methodref.param error for a parameter type that comes from the expansion of a varargs
// parameter, when javac applies a method reference in variable-arity mode.

import org.checkerframework.checker.nullness.qual.Nullable;

public class MethodRefVarargsParam {

  interface ThreeArgFunc {
    void run(String first, String second, @Nullable String third);
  }

  interface UnboundThreeArgFunc {
    void run(MethodRefVarargsParam receiver, String first, String second, @Nullable String third);
  }

  // Applicable to the arguments of `ThreeArgFunc.run` only in variable-arity mode:  `rest`
  // receives an array that contains the second and third arguments.  Its elements are non-null.
  static void consume(Object first, Object... rest) {}

  void consumeInstance(Object first, Object... rest) {}

  void nullableThirdArgument() {
    // The third argument corresponds to the second element of `rest`.
    // :: error: [methodref.param]
    ThreeArgFunc f = MethodRefVarargsParam::consume;
  }

  void nullableThirdArgumentUnbound() {
    // :: error: [methodref.param]
    UnboundThreeArgFunc f = MethodRefVarargsParam::consumeInstance;
  }
}
