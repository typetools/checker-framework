// The checker's visitor overrides only the two-argument reportPurityErrors, which suppresses every
// purity error in a method body or in a lambda body.  No such error is expected.  The error at an
// argument to a functional-interface parameter, which names the callee that requires the purity, is
// not an error in a body:  reportPurityErrors does not report it, and the override does not
// suppress it.

import java.util.function.Function;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class ReportingOverride {

  int count;

  @FunctionalInterface
  interface PureSupplier {
    @SideEffectFree
    int get();
  }

  @SideEffectFree
  int impureMethod() {
    return count++;
  }

  PureSupplier impureLambda() {
    return () -> count++;
  }

  @SideEffectFree
  static int call(Function<String, Integer> f) {
    return f.apply("");
  }

  int impureLambdaArgument() {
    // :: error: [purity.functional.argument]
    return call(s -> count++);
  }
}
