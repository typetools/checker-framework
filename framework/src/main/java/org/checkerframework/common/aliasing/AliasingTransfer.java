package org.checkerframework.common.aliasing;

import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.Tree;
import java.util.List;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.aliasing.qual.LeakedToResult;
import org.checkerframework.common.aliasing.qual.NonLeaked;
import org.checkerframework.common.aliasing.qual.Unique;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.ObjectCreationNode;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFTransfer;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.javacutil.TreeUtils;

/**
 * Type refinement is treated in the usual way, except that at (pseudo-)assignments the RHS might
 * lose its type refinement, before the LHS is type-refined.
 *
 * <p>The RHS always loses its type refinement (it is widened to {@literal @}MaybeAliased, and its
 * declared type must have been {@literal @}MaybeAliased) except in the following cases:
 *
 * <ol>
 *   <li>The RHS is a fresh expression.
 *   <li>The LHS is a {@literal @}NonLeaked formal parameter and the RHS is an argument in a method
 *       call or constructor invocation.
 *   <li>The LHS is a {@literal @}LeakedToResult formal parameter, the RHS is an argument in a
 *       method call or constructor invocation, and the method's return value is discarded.
 * </ol>
 */
public class AliasingTransfer extends CFTransfer {

  /** The annotated type factory. */
  private final AnnotatedTypeFactory factory;

  /**
   * Creates a new AliasingTransfer.
   *
   * @param analysis the CFAbstractAnalysis
   */
  public AliasingTransfer(CFAbstractAnalysis<CFValue, CFStore, CFTransfer> analysis) {
    super(analysis);
    factory = analysis.getTypeFactory();
  }

  /**
   * Case 1: For every assignment, the LHS is refined if the RHS has type {@code @Unique} and is a
   * method or constructor invocation. Otherwise, neither the LHS nor the RHS keeps a refinement,
   * nor does any expression that depends on the LHS or might alias it; see {@link
   * #processCommonAssignment}.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitAssignment(
      AssignmentNode n, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitAssignment(n, in);
    if (!isFreshUnique(n.getExpression())) {
      // The value of the assignment expression is an alias of the RHS. The store cannot represent
      // the assignment expression (which has a side effect), so processCommonAssignment did not
      // widen it. Discard the RHS's value, which super.visitAssignment computed before the
      // assignment.
      result.setResultValue(null);
    }
    return result;
  }

  /**
   * If the RHS is not a fresh {@code @Unique} expression, widens the LHS and the RHS, which are
   * aliases of one another, in the store. Widening the LHS also removes the refinements of
   * expressions in the store that depend on the LHS or that might alias it, such as {@code x.f}
   * after an assignment to {@code x}. The value of the assignment expression is also an alias, but
   * the store cannot represent it; {@link #visitAssignment} discards that value.
   */
  @Override
  protected void processCommonAssignment(
      TransferInput<CFValue, CFStore> in, Node lhs, Node rhs, CFStore store, CFValue rhsValue) {
    if (isFreshUnique(rhs)) {
      super.processCommonAssignment(in, lhs, rhs, store, rhsValue);
      return;
    }
    store.updateForAssignment(lhs, null);
    // updateForAssignment(lhs, null) does not remove the value of a local variable LHS.
    store.clearValue(JavaExpression.fromNode(lhs));
    store.clearValue(JavaExpression.fromNode(rhs));
  }

  /**
   * Returns true if {@code rhs} is a method or constructor invocation whose type is
   * {@code @Unique}.
   *
   * <p>If this method returns true, then each evaluation of {@code rhs} yields a new object that
   * nothing else references. Thus, the store does not represent the expression.
   *
   * @param rhs the right-hand side of an assignment
   * @return true if {@code rhs} is a fresh {@code @Unique} expression
   */
  private boolean isFreshUnique(Node rhs) {
    if (!(rhs instanceof MethodInvocationNode || rhs instanceof ObjectCreationNode)) {
      return false;
    }
    Tree rhsTree = rhs.getTree();
    return rhsTree != null && factory.getAnnotatedType(rhsTree).hasPrimaryAnnotation(Unique.class);
  }

  /**
   * Handles pseudo-assignments. Called by {@code CFAbstractTransfer.visitMethodInvocation()}.
   *
   * <p>Case 2: Given a method call, traverses all formal parameters of the method declaration, and
   * if a parameter doesn't have the {@literal @}NonLeaked or {@literal @}LeakedToResult
   * annotations, removes the node of the respective argument in the method call from the store. If
   * a parameter has {@literal @}LeakedToResult, {@code visitMethodInvocation()} handles it. An
   * unboxing call does not leak its receiver, so this method leaves the store unchanged for it.
   */
  @Override
  protected void processPostconditions(
      Node n, CFStore store, ExecutableElement executableElement, @Nullable ExpressionTree tree) {
    // TODO: Process ObjectCreationNode here after fixing issue:
    // https://github.com/eisop/checker-framework/issues/400
    if (!(n instanceof MethodInvocationNode min)) {
      return;
    }
    // An unboxing call, such as `b.booleanValue()` or one that the CFG inserts, has no arguments
    // and
    // returns a primitive, so it does not leak its receiver.
    if (min.isUnboxing()) {
      return;
    }
    // A call without a tree, such as an unboxing call in a custom CFG, is not an enum super call.
    MethodInvocationTree invocationTree = min.getTree();
    if (invocationTree != null && TreeUtils.isEnumSuperCall(invocationTree)) {
      // Skipping the init() method for enums.
      return;
    }
    List<Node> args = min.getArguments();
    List<? extends VariableElement> params = executableElement.getParameters();
    assert (args.size() == params.size())
        : "Number of arguments in "
            + "method call "
            + min
            + " has "
            + args.size()
            + " arguments, method declaration has "
            + params.size()
            + " parameters: "
            + executableElement.getSimpleName();

    AnnotatedExecutableType annotatedType = factory.getAnnotatedType(executableElement);
    List<AnnotatedTypeMirror> paramTypes = annotatedType.getParameterTypes();
    for (int i = 0; i < args.size(); i++) {
      Node arg = args.get(i);
      AnnotatedTypeMirror paramType = paramTypes.get(i);
      if (!paramType.hasPrimaryAnnotation(NonLeaked.class)
          && !paramType.hasPrimaryAnnotation(LeakedToResult.class)) {
        store.clearValue(JavaExpression.fromNode(arg));
      }
    }

    // Now, doing the same as above for the receiver parameter
    Node receiver = min.getTarget().getReceiver();
    AnnotatedDeclaredType receiverType = annotatedType.getReceiverType();
    if (receiverType != null
        && !receiverType.hasPrimaryAnnotation(LeakedToResult.class)
        && !receiverType.hasPrimaryAnnotation(NonLeaked.class)) {
      store.clearValue(JavaExpression.fromNode(receiver));
    }
  }

  /**
   * Case 3: Given a method invocation expression, if the parent of the expression is not a
   * statement, checks whether any arguments of the method call are annotated as
   * {@literal @}LeakedToResult and removes them from the store, since they might be leaked.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitMethodInvocation(
      MethodInvocationNode n, TransferInput<CFValue, CFStore> in) {
    // A method call in a custom CFG might have no tree, and then its parent is unknown.  Treat such
    // a call conservatively, as if its parent is not a statement.
    boolean parentIsStatement =
        n.getTree() != null
            && n.getTreePath().getParentPath().getLeaf() instanceof ExpressionStatementTree;

    if (!parentIsStatement) {

      ExecutableElement methodElement = n.getTarget().getMethod();
      List<Node> args = n.getArguments();
      List<? extends VariableElement> params = methodElement.getParameters();
      assert (args.size() == params.size())
          : "Number of arguments in "
              + "the method call "
              + n
              + " is different from the"
              + " number of parameters for the method declaration: "
              + methodElement.getSimpleName();
      // Clear values in the stores that super.visitMethodInvocation reads.  If `in` has a
      // then-store and an else-store, then `in.getRegularStore()` returns a new store each time,
      // so clearing a value in it would have no effect.
      List<CFStore> stores =
          in.containsTwoStores()
              ? List.of(in.getThenStore(), in.getElseStore())
              : List.of(in.getRegularStore());

      for (int i = 0; i < args.size(); i++) {
        Node arg = args.get(i);
        VariableElement param = params.get(i);
        if (factory.getAnnotatedType(param).hasPrimaryAnnotation(LeakedToResult.class)) {
          // If argument can leak to result, and parent is not a
          // single statement, remove that node from store.
          JavaExpression argExpr = JavaExpression.fromNode(arg);
          for (CFStore store : stores) {
            store.clearValue(argExpr);
          }
        }
      }

      // Now, doing the same as above for the receiver parameter
      Node receiver = n.getTarget().getReceiver();
      AnnotatedExecutableType annotatedType = factory.getAnnotatedType(methodElement);
      AnnotatedDeclaredType receiverType = annotatedType.getReceiverType();
      if (receiverType != null && receiverType.hasPrimaryAnnotation(LeakedToResult.class)) {
        JavaExpression receiverExpr = JavaExpression.fromNode(receiver);
        for (CFStore store : stores) {
          store.clearValue(receiverExpr);
        }
      }
    }
    // If parent is a statement, processPostconditions will handle the pseudo-assignments.
    return super.visitMethodInvocation(n, in);
  }
}
