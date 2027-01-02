package org.checkerframework.framework.testchecker.treelessconversion;

import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFTransfer;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;

/**
 * The transfer function of the TreelessConversion Checker. For each boxing or unboxing conversion
 * of the CFG, it also analyzes a copy of the conversion that has no tree, with an empty store, and
 * checks that the copy gets the same qualifiers as the conversion.
 */
public class TreelessConversionTransfer extends CFTransfer {

  /**
   * Creates a new TreelessConversionTransfer.
   *
   * @param analysis the analysis
   */
  public TreelessConversionTransfer(CFAbstractAnalysis<CFValue, CFStore, CFTransfer> analysis) {
    super(analysis);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitMethodInvocation(
      MethodInvocationNode n, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitMethodInvocation(n, in);
    if (n.getTree() != null && (n.isBoxing() || n.isUnboxing())) {
      MethodInvocationNode treeless =
          new MethodInvocationNode(
              null,
              n.getTarget(),
              n.getArguments(),
              n.getTreePath(),
              n.isBoxing()
                  ? MethodInvocationNode.BoxingConversion.BOXING
                  : MethodInvocationNode.BoxingConversion.UNBOXING);
      // Dataflow adapts the qualifiers of an unboxing call only if it is not in the source code.
      treeless.setInSource(n.getInSource());
      TransferInput<CFValue, CFStore> emptyInput =
          new TransferInput<>(treeless, analysis, analysis.createEmptyStore(sequentialSemantics));
      CFValue treelessValue = super.visitMethodInvocation(treeless, emptyInput).getResultValue();
      CFValue value = result.getResultValue();
      if (treelessValue == null
          || value == null
          || !AnnotationUtils.areSame(treelessValue.getAnnotations(), value.getAnnotations())) {
        throw new BugInCF(
            "conversion %s without a tree has value %s; with a tree, %s", n, treelessValue, value);
      }
    }
    return result;
  }
}
