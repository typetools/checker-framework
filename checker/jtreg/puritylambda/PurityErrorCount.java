import java.util.function.Function;
import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.SideEffectFree;

/**
 * Tests the number of purity errors at a single line, and the declaration that each one names. The
 * flow tests' expected diagnostics cannot tell one error from two errors with the same key on the
 * same line.
 */
public class PurityErrorCount {

  interface PureFunction<T, R> extends Function<T, R> {
    @Override
    @SideEffectFree
    R apply(T t);
  }

  @SideEffectFree
  static int callee(Function<String, Integer> f, String s) {
    return 0;
  }

  int count = 0;

  void lambdaArgument(String s) {
    // The checker checks the body both against `PureFunction.apply` and as an argument to
    // `callee`, but it reports the body's field assignment (`purity.assign.field`) once, naming
    // the method that it checks first.  The checker also reports that the argument is less pure
    // than
    // `callee` requires (`purity.functional.argument`).
    callee((PureFunction<String, Integer>) t -> count++, s);
  }

  interface DetFunction<T, R> extends Function<T, R> {
    @Override
    @Deterministic
    R apply(T t);
  }

  int impure(String s) {
    return count++;
  }

  void lambdaWithItsOwnRequirement(String s) {
    // `DetFunction.apply` requires determinism and `callee` requires side-effect-freedom.  The
    // checker reports the body's call once for each requirement, naming the method that imposes
    // the requirement.
    callee((DetFunction<String, Integer>) t -> impure(t), s);
  }

  void localClassInLambda() {
    // The checker checks the initializer of `i` both as part of the lambda and as part of the
    // constructor, but it reports the initializer's field assignment once.
    PureFunction<String, Integer> f =
        t -> {
          class Local {
            int i = count++;

            @SideEffectFree
            Local() {}
          }
          return 0;
        };
  }
}
