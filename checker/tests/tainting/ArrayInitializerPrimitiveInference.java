// While type argument inference for an array initializer is in progress, the type of the
// initializer is the method's declared return type, such as `T`, to which unboxing conversion does
// not apply.  A type-checker must not crash when it converts such a type to the array's primitive
// component type.

import java.util.Collections;
import java.util.List;

// TODO: Move this file to `framework/tests/all-systems/java8inference/`, and remove the warning
// suppression, when type-checkers no longer cache the type that an initializer has while inference
// for it is in progress.  See https://github.com/typetools/checker-framework/pull/8904 .
@SuppressWarnings("tainting:array.initializer") // the cached type `T` is not a subtype of `int`
public class ArrayInitializerPrimitiveInference {
  static void take(int[] a) {}

  void variable() {
    int[] a = {Collections.max(List.of(1, 2))};
  }

  void widened() {
    long[] a = new long[] {Collections.max(List.of(1, 2))};
  }

  void argument() {
    take(new int[] {Collections.max(List.of(1, 2))});
  }

  void inferredVariableType() {
    var a = new int[] {Collections.max(List.of(1, 2))};
  }
}
