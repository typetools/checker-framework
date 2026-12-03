// Test the resolution of polymorphic qualifiers for method references to varargs methods.  Whether
// or not the functional interface method is varargs, javac applies such a reference in
// variable-arity mode only if it is not applicable in fixed-arity mode.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;

public class MethodRefVarargsPoly {

  interface VarargsFunc {
    void run(String... args);
  }

  interface TwoArgFunc {
    @NonNull Object run(@Nullable String first, String second);
  }

  interface NestedArrayFunc {
    @NonNull Object run(String @NonNull [] @Nullable [] arrays);
  }

  // Applicable to the arguments of `VarargsFunc.run` only in variable-arity mode:  `first`
  // receives the String[] and `rest` is empty.
  static void consume(@PolyNull Object first, Object... rest) {}

  // Applicable to the arguments of `TwoArgFunc.run` only in variable-arity mode:  `rest`
  // receives an array that contains the second argument.
  static @PolyNull Object pick(@PolyNull Object first, Object... rest) {
    return first;
  }

  // Applicable to the argument of `NestedArrayFunc.run` in fixed-arity mode:  `rest` receives the
  // String[][], whose elements are nullable.
  static @PolyNull Object firstOf(@PolyNull Object... rest) {
    return rest[0];
  }

  void variableArityFromVarargs() {
    VarargsFunc f = MethodRefVarargsPoly::consume;
  }

  void variableArityFromFixedArity() {
    // :: error: [methodref.return]
    TwoArgFunc f = MethodRefVarargsPoly::pick;
  }

  void fixedArity() {
    // :: error: [methodref.return]
    NestedArrayFunc f = MethodRefVarargsPoly::firstOf;
  }
}
