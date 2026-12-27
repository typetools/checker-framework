// In this class, the checker's visitor scans the body of a lambda without calling
// BaseTypeVisitor.visitLambdaExpression, which would check the body against the purity that a
// callee requires of the lambda.  The invocation checks the body instead, after it scans its
// arguments, so the overridden reportPurityErrors still reports a purityreporting.override error
// in the body.

import java.util.function.Function;
import org.checkerframework.dataflow.qual.SideEffectFree;

public class SkippedLambdaVisit {

  int count;

  @SideEffectFree
  static int call(Function<String, Integer> f) {
    return f.apply("");
  }

  SkippedLambdaVisit(Function<String, Integer> f) {}

  @SideEffectFree
  SkippedLambdaVisit(Function<String, Integer> f, int i) {}

  int impureLambdaArgument() {
    // :: error: [purity.functional.argument] :: error: [purityreporting.override]
    return call(s -> count++);
  }

  int nestedCalls() {
    // In the second operand, the inner call, in the body of the outer call's lambda argument,
    // finishes before the outer call does.  Each call checks only its own lambda argument.
    // :: error: [purity.functional.argument] :: error: [purityreporting.override]
    return call(s -> count++) + call(s -> call(t -> 0));
  }

  int nestedCallInImpureLambda() {
    // The outer call must report the error in its lambda argument.  If the inner call, which
    // finishes first, reported it, the visitor would issue purityreporting.override.elsewhere.
    // :: error: [purity.functional.argument] :: error: [purityreporting.override]
    return call(s -> call(t -> 0) + count++);
  }

  Object constructorArgument() {
    // :: error: [purity.functional.argument] :: error: [purityreporting.override]
    return new SkippedLambdaVisit(s -> count++, 0);
  }

  // The constructor requires no purity of its argument.
  Object unconstrainedConstructorArgument() {
    return new SkippedLambdaVisit(s -> count++);
  }
}
