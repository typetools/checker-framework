package org.checkerframework.checker.interning;

import com.sun.source.tree.Tree;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.CaseNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NullLiteralNode;
import org.checkerframework.framework.flow.CFAnalysis;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFTransfer;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.javacutil.TreeUtils;

/** The transfer function for the Interning Checker. */
public class InterningTransfer extends CFTransfer {

  /**
   * True while {@link #visitCase} runs. Then, {@link #strengthenAnnotationOfEqualTo} refines the
   * switch selector only to the type of a case constant that is {@code null} or an enum constant.
   */
  private boolean inVisitCase = false;

  /**
   * Creates a new InterningTransfer.
   *
   * @param analysis an analysis for the Interning Checker
   */
  public InterningTransfer(CFAnalysis analysis) {
    super(analysis);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This method refines the switch selector to the type of a case constant only if the case
   * constant is {@code null} or an enum constant. A selector that matches such a case constant is
   * the same object as the case constant. By contrast, a switch compares its selector to a boxed
   * primitive case constant by value and to a {@code String} case constant by {@code equals()}, so
   * a selector that matches such a case constant need not be the same object as the interned case
   * constant. Other than skipping that refinement, this method behaves like the superclass method.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitCase(
      CaseNode n, TransferInput<CFValue, CFStore> in) {
    inVisitCase = true;
    try {
      return super.visitCase(n, in);
    } finally {
      inVisitCase = false;
    }
  }

  @Override
  protected TransferResult<CFValue, CFStore> strengthenAnnotationOfEqualTo(
      TransferResult<CFValue, CFStore> res,
      Node firstNode,
      Node secondNode,
      @Nullable CFValue firstValue,
      @Nullable CFValue secondValue,
      boolean notEqualTo) {
    // In visitCase, firstNode is the case constant.
    if (inVisitCase && !isNullOrEnumConstant(firstNode)) {
      return res;
    }
    return super.strengthenAnnotationOfEqualTo(
        res, firstNode, secondNode, firstValue, secondValue, notEqualTo);
  }

  /**
   * Returns true if {@code node} is the {@code null} literal or an enum constant, such as {@code A}
   * or {@code E.A} in {@code enum E {A, B}}.
   *
   * @param node a node, such as a case constant
   * @return true if {@code node} is the {@code null} literal or an enum constant
   */
  private static boolean isNullOrEnumConstant(Node node) {
    if (node instanceof NullLiteralNode) {
      return true;
    }
    Tree tree = node.getTree();
    if (tree == null) {
      return false;
    }
    Element element = TreeUtils.elementFromTree(tree);
    return element != null && element.getKind() == ElementKind.ENUM_CONSTANT;
  }
}
