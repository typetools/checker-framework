package org.checkerframework.framework.testchecker.purityreporting;

import java.util.EnumSet;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.basetype.BaseTypeVisitor;
import org.checkerframework.dataflow.util.PurityChecker.PurityResult;
import org.checkerframework.dataflow.util.PurityKind;
import org.checkerframework.framework.testchecker.util.FlowTestAnnotatedTypeFactory;

/**
 * A visitor that overrides only the two-argument {@link #reportPurityErrors(PurityResult,
 * EnumSet)}, as a visitor written before the three-argument overload existed might. The override
 * suppresses every purity error, so a purity error in a test case shows that the override was
 * bypassed.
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

  @Override
  protected void reportPurityErrors(PurityResult result, EnumSet<PurityKind> expectedKinds) {
    // Report nothing.
  }
}
