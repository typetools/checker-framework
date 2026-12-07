// The checker's visitor overrides only the two-argument reportPurityErrors, which suppresses every
// purity error.  No purity error is expected, for a method body or for a lambda body.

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
    return call(s -> count++);
  }
}
