// The checker's visitor overrides only the two-argument reportPurityErrors, which reports no purity
// error in a method body or in a lambda body.  Instead, it reports a purityreporting.override error
// at each tree that makes the body impure, which shows that the override was called.  The error at
// an argument to a functional-interface parameter, which names the callee that requires the purity,
// is not an error in a body:  reportPurityErrors does not report it, and the override does not
// suppress it.  The body of a lambda argument is checked against the purity that the callee
// requires of it, so the override also reports a purityreporting.override error in that body.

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
    // :: error: [purityreporting.override]
    return count++;
  }

  PureSupplier impureLambda() {
    // :: error: [purityreporting.override]
    return () -> count++;
  }

  @SideEffectFree
  static int call(Function<String, Integer> f) {
    return f.apply("");
  }

  int impureLambdaArgument() {
    // :: error: [purity.functional.argument] :: error: [purityreporting.override]
    return call(s -> count++);
  }
}
