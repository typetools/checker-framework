// A method reference to a method of a top-level class that javac processes later, whose body
// might not be attributed when the method reference is checked.

import java.util.function.Function;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class PurityFunctionalMethodRefLaterClass {

  @FunctionalInterface
  interface UnannotatedApplier {
    int apply(Function<String, Integer> f, String s);
  }

  @FunctionalInterface
  interface UnannotatedObjectMaker {
    Object make(Function<String, Integer> f);
  }

  void references() {
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedApplier a = PurityFunctionalMethodRefLater::apply;
    // Overwriting f does not read it, even in a body that has not been attributed.
    UnannotatedApplier b = PurityFunctionalMethodRefLater::overwrite;
    // The index of the array access calls f.
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedApplier c = PurityFunctionalMethodRefLater::overwriteArray;
    // Returning f, cast or as a result of a conditional expression, does not call it, even in a
    // body that has not been attributed.
    UnannotatedObjectMaker d = PurityFunctionalMethodRefLater::castAndReturn;
    UnannotatedObjectMaker e = PurityFunctionalMethodRefLater::conditionalReturn;
    // A call through a cast of f still relies on the purity of the argument.
    // :: error: [purity.methodref.functional.parameter]
    UnannotatedObjectMaker g = PurityFunctionalMethodRefLater::castAndCall;
  }
}

class PurityFunctionalMethodRefLater {

  static boolean enabled;

  @SideEffectFree
  static int apply(Function<String, Integer> f, String s) {
    return f.apply(s);
  }

  @SideEffectFree
  static int overwrite(Function<String, Integer> f, String s) {
    f = null;
    return 0;
  }

  @SideEffectFree
  static int overwriteArray(Function<String, Integer> f, String s) {
    int[] a = new int[1];
    // :: error: [purity.assign.array]
    a[f.apply(s)] = 0;
    return 0;
  }

  @SideEffectFree
  static Object castAndReturn(Function<String, Integer> f) {
    return (Object) f;
  }

  @SideEffectFree
  static Object conditionalReturn(Function<String, Integer> f) {
    return enabled ? f : null;
  }

  @SideEffectFree
  static Object castAndCall(Function<String, Integer> f) {
    // :: error: [purity.call]
    return ((Function<String, Integer>) f).apply("");
  }
}
