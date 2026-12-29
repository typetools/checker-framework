package org.checkerframework.framework.testchecker.purityreporting;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.LambdaExpressionTree;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.basetype.BaseTypeVisitor;
import org.checkerframework.dataflow.util.PurityChecker.PurityResult;
import org.checkerframework.dataflow.util.PurityChecker.PurityResult.ImpurityReason;
import org.checkerframework.dataflow.util.PurityKind;
import org.checkerframework.framework.testchecker.util.FlowTestAnnotatedTypeFactory;
import org.checkerframework.javacutil.TreePathUtil;

/**
 * A visitor that overrides only the two-argument {@link #reportPurityErrors(PurityResult,
 * EnumSet)}, as a visitor written before the three-argument overload existed might. The override
 * suppresses every purity error, so a purity error in a test case shows that the override was
 * bypassed. Instead, the override reports a {@code purityreporting.override} error at each tree
 * that makes the checked code impure, so a missing {@code purityreporting.override} error shows
 * that the override was not called.
 */
public class PurityReportingVisitor extends BaseTypeVisitor<FlowTestAnnotatedTypeFactory> {

  /**
   * Creates a PurityReportingVisitor.
   *
   * @param checker the checker that uses this visitor
   */
  public PurityReportingVisitor(BaseTypeChecker checker) {
    super(checker);
  }

  @Override
  protected FlowTestAnnotatedTypeFactory createTypeFactory() {
    return new FlowTestAnnotatedTypeFactory(checker);
  }

  /**
   * In a class named {@code SkippedLambdaVisit}, scans the body of a lambda without calling {@code
   * super}, as a checker's visitor might. Then the lambda's body is checked against the purity that
   * a callee requires of it when the invocation finishes scanning its arguments.
   */
  @Override
  public Void visitLambdaExpression(LambdaExpressionTree tree, Void p) {
    ClassTree enclosingClass = TreePathUtil.enclosingClass(getCurrentPath());
    if (enclosingClass != null
        && enclosingClass.getSimpleName().contentEquals("SkippedLambdaVisit")) {
      return scan(tree.getBody(), p);
    }
    return super.visitLambdaExpression(tree, p);
  }

  @Override
  protected void reportPurityErrors(PurityResult result, EnumSet<PurityKind> expectedKinds) {
    // Report no purity error, but show that this method was called.  Use the same reasons that
    // the default implementation reports.
    EnumSet<PurityKind> violations = EnumSet.copyOf(expectedKinds);
    violations.removeAll(result.getKinds());
    List<ImpurityReason> reasons = new ArrayList<>(result.getNotBothReasons());
    if (violations.contains(PurityKind.SIDE_EFFECT_FREE)) {
      reasons.addAll(result.getNotSEFreeReasons());
    }
    if (violations.contains(PurityKind.DETERMINISTIC)) {
      reasons.addAll(result.getNotDetReasons());
    }
    for (ImpurityReason reason : reasons) {
      checker.reportError(
          reason.tree(),
          // An error specific to this checker, with no corresponding text in a
          // messages.properties file; this checker is just for testing.
          "purityreporting.override",
          reason.msgId());
    }
  }
}
