package org.checkerframework.checker.rlccalledmethods;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.calledmethods.CalledMethodsTransfer;
import org.checkerframework.checker.mustcall.CreatesMustCallForToJavaExpression;
import org.checkerframework.checker.mustcall.MustCallAnnotatedTypeFactory;
import org.checkerframework.checker.mustcall.MustCallChecker;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.resourceleak.MustCallConsistencyAnalyzer;
import org.checkerframework.common.accumulation.AccumulationStore;
import org.checkerframework.common.accumulation.AccumulationValue;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.ObjectCreationNode;
import org.checkerframework.dataflow.cfg.node.SwitchExpressionNode;
import org.checkerframework.dataflow.cfg.node.TernaryExpressionNode;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionConverter;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/** The transfer function for the resource-leak extension to the called-methods type system. */
public class RLCCalledMethodsTransfer extends CalledMethodsTransfer {

  /**
   * Shadowed because we must dispatch to the Resource Leak Checker's version of
   * getTypeFactoryOfSubchecker to get the correct MustCallAnnotatedTypeFactory.
   */
  private final RLCCalledMethodsAnnotatedTypeFactory rlTypeFactory;

  /**
   * Create a new resource leak transfer function.
   *
   * @param analysis the analysis. Its type factory must be a {@link
   *     RLCCalledMethodsAnnotatedTypeFactory}.
   */
  public RLCCalledMethodsTransfer(RLCCalledMethodsAnalysis analysis) {
    super(analysis);
    this.rlTypeFactory = (RLCCalledMethodsAnnotatedTypeFactory) analysis.getTypeFactory();
  }

  @Override
  public TransferResult<AccumulationValue, AccumulationStore> visitTernaryExpression(
      TernaryExpressionNode node, TransferInput<AccumulationValue, AccumulationStore> input) {
    TransferResult<AccumulationValue, AccumulationStore> result =
        super.visitTernaryExpression(node, input);
    if (!TypesUtils.isPrimitiveOrBoxed(node.getType())) {
      // Add the synthetic variable created during CFG construction to the temporary
      // variable map (rather than creating a redundant temp var)
      rlTypeFactory.addTempVar(node.getTernaryExpressionVar(), node.getTree());
    }
    return result;
  }

  @Override
  public TransferResult<AccumulationValue, AccumulationStore> visitSwitchExpressionNode(
      SwitchExpressionNode node, TransferInput<AccumulationValue, AccumulationStore> input) {
    TransferResult<AccumulationValue, AccumulationStore> result =
        super.visitSwitchExpressionNode(node, input);
    if (!TypesUtils.isPrimitiveOrBoxed(node.getType())) {
      // Add the synthetic variable created during CFG construction to the temporary
      // variable map (rather than creating a redundant temp var)
      rlTypeFactory.addTempVar(node.getSwitchExpressionVar(), node.getTree());
    }
    return result;
  }

  @Override
  public TransferResult<AccumulationValue, AccumulationStore> visitMethodInvocation(
      MethodInvocationNode node, TransferInput<AccumulationValue, AccumulationStore> input) {

    // Do this before the call to super, which merges the invoked method's postconditions into the
    // store.  If a postcondition about the receiver were merged into an entry for the same field of
    // a different enclosing object, then `accumulate` would discard the postcondition too.
    // `accumulate` and the processing of postconditions ignore a cast of the receiver.
    Node receiverNode = withoutReferenceCasts(node.getTarget().getReceiver());
    if (JavaExpression.fromNode(receiverNode) instanceof FieldAccess target) {
      if (input.containsTwoStores()) {
        discardOtherEnclosingObject(input.getThenStore(), target, receiverNode);
        discardOtherEnclosingObject(input.getElseStore(), target, receiverNode);
      } else {
        discardOtherEnclosingObject(input.getRegularStore(), target, receiverNode);
      }
    }

    TransferResult<AccumulationValue, AccumulationStore> result =
        super.visitMethodInvocation(node, input);

    handleCreatesMustCallFor(node, result);
    updateStoreWithTempVar(result, node);

    // If there is a temporary variable for the receiver, update its type.
    Node receiver = node.getTarget().getReceiver();
    MustCallAnnotatedTypeFactory mcAtf =
        rlTypeFactory.getTypeFactoryOfSubchecker(MustCallChecker.class);
    Node accumulationTarget = mcAtf.getTempVar(receiver);
    if (accumulationTarget != null) {
      String methodName = node.getTarget().getMethod().getSimpleName().toString();
      methodName = rlTypeFactory.adjustMethodNameUsingValueChecker(methodName, node.getTree());
      accumulate(accumulationTarget, result, methodName);
    }

    return result;
  }

  /**
   * {@inheritDoc}
   *
   * <p>A store has a single entry for {@code this.f} and {@code Outer.this.f}, because {@link
   * ThisReference#equals} ignores the type. If the entry was recorded for the same field of a
   * different enclosing object than {@code node} accesses, then this implementation first discards
   * the entry, so that the new entry's key and value describe only {@code node}. It retains the
   * entry if {@code node} might have been reassigned, because then {@code super.accumulate} does
   * not accumulate into {@code node}.
   */
  @Override
  protected void accumulate(
      Node node,
      TransferResult<AccumulationValue, AccumulationStore> result,
      int invocationIndex,
      String... values) {
    if (JavaExpression.fromNode(node) instanceof FieldAccess target
        && !mightHaveBeenReassigned(node, target, invocationIndex)) {
      if (result.containsTwoStores()) {
        discardOtherEnclosingObject(result.getThenStore(), target, node);
        discardOtherEnclosingObject(result.getElseStore(), target, node);
      } else {
        discardOtherEnclosingObject(result.getRegularStore(), target, node);
      }
      Map<TypeMirror, AccumulationStore> exceptionalStores = result.getExceptionalStores();
      if (exceptionalStores != null) {
        for (AccumulationStore exceptionalStore : exceptionalStores.values()) {
          discardOtherEnclosingObject(exceptionalStore, target, node);
        }
      }
    }
    super.accumulate(node, result, invocationIndex, values);
  }

  /**
   * Removes the store's entry for {@code target} if the entry was recorded for the same field of a
   * different enclosing object, as when the entry is for {@code Outer.this.f} and {@code target} is
   * {@code this.f} or {@code super.f}.
   *
   * @param store a store, which this method side-effects
   * @param target a field access
   * @param node the node for {@code target}
   */
  private void discardOtherEnclosingObject(AccumulationStore store, FieldAccess target, Node node) {
    if (store.getFieldValue(target) == null) {
      return;
    }
    for (FieldAccess key : store.getFieldValues().keySet()) {
      if (key.equals(target)) {
        TypeElement targetClass = thisClass(target, node);
        TypeElement keyClass = thisClass(key, node);
        // The type of a `this` in a store might be a supertype of the class whose `this` it is, so
        // a difference in type matters only if one class encloses the other.
        if (isNestedIn(keyClass, targetClass) || isNestedIn(targetClass, keyClass)) {
          store.clearValue(target);
        }
        return;
      }
    }
  }

  /**
   * Returns the class of the {@code this} or {@code super} within {@code expr}. An unqualified
   * {@code super} denotes the innermost enclosing object, whatever its type is.
   *
   * @param expr a field access
   * @param node a node in the code that is being analyzed
   * @return the class whose {@code this} the {@code this} or {@code super} within {@code expr}
   *     denotes, or null if there is none or it cannot be determined
   */
  private @Nullable TypeElement thisClass(FieldAccess expr, Node node) {
    ThisReference thisReference = expr.containedOfClass(ThisReference.class);
    if (thisReference != null) {
      return TypesUtils.getTypeElement(thisReference.getType());
    }
    Tree tree = node.getTree();
    if (tree == null || !expr.containsOfClass(SuperReference.class)) {
      return null;
    }
    TreePath path = rlTypeFactory.getPath(tree);
    ClassTree enclosingClass = path == null ? null : TreePathUtil.enclosingClass(path);
    return enclosingClass == null ? null : TreeUtils.elementFromDeclaration(enclosingClass);
  }

  /**
   * Returns true if the declaration of {@code outer} encloses that of {@code inner}. Returns false
   * if the two are the same class or if either is null.
   *
   * @param inner a class, or null
   * @param outer a class, or null
   * @return true if the declaration of {@code outer} encloses that of {@code inner}
   */
  private static boolean isNestedIn(@Nullable TypeElement inner, @Nullable TypeElement outer) {
    if (inner == null || outer == null) {
      return false;
    }
    for (Element e = inner.getEnclosingElement(); e != null; e = e.getEnclosingElement()) {
      if (e.equals(outer)) {
        return true;
      }
    }
    return false;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Returns false if {@code node} is a temporary variable, because no source code can assign to
   * a temporary variable. Returning early also avoids computing the {@code TreePath} of the
   * temporary variable's tree, which is not in the source; searching for that path would scan the
   * whole compilation unit.
   */
  @Override
  protected boolean mightHaveBeenReassigned(Node node, JavaExpression target, int invocationIndex) {
    if (rlTypeFactory.isTempVar(node)) {
      return false;
    }
    return super.mightHaveBeenReassigned(node, target, invocationIndex);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation also returns true if the postcondition is about an enclosing object of
   * the receiver, as in {@code @EnsuresCalledMethods(value = "Outer.this.f", methods = "close")} on
   * a method of an inner class of {@code Outer}. Viewpoint adaptation replaces {@code Outer.this}
   * by the receiver of the invocation, so {@code expr} denotes a field of the wrong object.
   */
  @Override
  protected boolean postconditionExpressionMightHaveBeenReassigned(
      JavaExpression expr, String expressionString, @Nullable ExpressionTree invocationTree) {
    return (invocationTree instanceof MethodInvocationTree invocation
            && refersToEnclosingObject(expressionString, TreeUtils.elementFromUse(invocation)))
        || super.postconditionExpressionMightHaveBeenReassigned(
            expr, expressionString, invocationTree);
  }

  /**
   * Returns true if {@code expressionString} contains a {@code this}, such as {@code Outer.this},
   * that denotes an enclosing object of the receiver of {@code method}.
   *
   * @param expressionString an expression, as written in an annotation on {@code method}
   * @param method a method
   * @return true if {@code expressionString} refers to an enclosing object of the receiver of
   *     {@code method}
   */
  private boolean refersToEnclosingObject(String expressionString, ExecutableElement method) {
    JavaExpression declaredExpr;
    try {
      declaredExpr =
          StringToJavaExpression.atMethodDecl(expressionString, method, rlTypeFactory.getChecker());
    } catch (JavaExpressionParseException e) {
      // The parse at the call site succeeded, so this should not happen.  Be conservative.
      return true;
    }
    ThisReference declaredThis = declaredExpr.containedOfClass(ThisReference.class);
    return declaredThis != null
        && !Objects.equals(
            TypesUtils.getTypeElement(declaredThis.getType()),
            ElementUtils.enclosingTypeElement(method));
  }

  /**
   * Returns a copy of {@code store} in which every fact about {@code field} comes from the
   * postconditions of the method that {@code invocation} invokes. The result does not reflect any
   * other effect of the invocation.
   *
   * @param invocation a method invocation
   * @param store the store before {@code invocation}; it is not side-effected
   * @param field a field access
   * @return a copy of {@code store} whose facts about {@code field} are those that the
   *     postconditions of the invoked method guarantee
   */
  /*package-private*/ AccumulationStore withOnlyPostconditionsAbout(
      MethodInvocationNode invocation, AccumulationStore store, JavaExpression field) {
    AccumulationStore result = store.copy();
    result.clearValue(field);
    // There is no need to call processConditionalPostconditions afterward, because clients only
    // look
    // up values in the result.
    processPostconditions(
        invocation, result, invocation.getTarget().getMethod(), invocation.getTree());
    return result;
  }

  /**
   * Clears the called-methods stores, including the exceptional stores, of all information about
   * the target if an @CreatesMustCallFor method is invoked and the type factory can create
   * obligations. Otherwise, does nothing.
   *
   * @param n a method invocation
   * @param result the transfer result whose stores should be cleared of information
   */
  private void handleCreatesMustCallFor(
      MethodInvocationNode n, TransferResult<AccumulationValue, AccumulationStore> result) {
    if (!rlTypeFactory.canCreateObligations()) {
      return;
    }

    List<JavaExpression> targetExprs =
        CreatesMustCallForToJavaExpression.getCreatesMustCallForExpressionsAtInvocation(
            n, rlTypeFactory, rlTypeFactory);
    AnnotationMirror defaultType = rlTypeFactory.top;
    TreePath path = n.getTreePath();
    for (JavaExpression targetExpr : targetExprs) {
      AccumulationValue defaultTypeValue =
          analysis.createSingleAnnotationValue(defaultType, targetExpr.getType());
      if (result.containsTwoStores()) {
        resetValue(result.getThenStore(), targetExpr, defaultTypeValue, path);
        resetValue(result.getElseStore(), targetExpr, defaultTypeValue, path);
      } else {
        resetValue(result.getRegularStore(), targetExpr, defaultTypeValue, path);
      }
      // The invoked method might have created the obligation before throwing an exception.
      Map<TypeMirror, AccumulationStore> exceptionalStores = result.getExceptionalStores();
      if (exceptionalStores != null) {
        for (AccumulationStore exceptionalStore : exceptionalStores.values()) {
          resetValue(exceptionalStore, targetExpr, defaultTypeValue, path);
        }
      }
    }
  }

  /**
   * Replaces the store's value for {@code target}, and for every other expression in the store that
   * differs from {@code target} only in whether it uses {@code this} or a qualified {@code super}.
   *
   * <p>A qualified {@code super}, as in {@code Outer.super} or {@code Iface.super}, denotes a
   * {@code this} object, but it is represented as a field access. Therefore, a store has separate
   * entries for {@code this.f} and {@code Outer.super.f}, which might be the same field. The store
   * does not distinguish {@code this} from {@code Outer.this}, so this method replaces at least the
   * information about {@code target}.
   *
   * @param store a store, which this method side-effects
   * @param target the expression whose value to replace
   * @param value the new value
   * @param path the path to the code that contains {@code target}
   */
  private static void resetValue(
      AccumulationStore store, JavaExpression target, AccumulationValue value, TreePath path) {
    JavaExpression normalizedTarget = qualifiedSuperToThis(target, path);
    store.replaceValue(target, value);
    store.replaceValue(normalizedTarget, value);
    // Copy the keys because the loop body side-effects the store.
    for (FieldAccess key : new ArrayList<>(store.getFieldValues().keySet())) {
      if (!key.equals(normalizedTarget)
          && qualifiedSuperToThis(key, path).equals(normalizedTarget)) {
        store.replaceValue(key, value);
      }
    }
  }

  /**
   * Returns {@code expr} with every qualified {@code super} within it, as in {@code Outer.super.f},
   * replaced by the {@code this} reference that denotes the same object.
   *
   * @param expr an expression
   * @param path the path to the code that contains {@code expr}
   * @return {@code expr}, with every qualified {@code super} replaced by {@code this}
   */
  private static JavaExpression qualifiedSuperToThis(JavaExpression expr, TreePath path) {
    // A qualified `super` is represented as a field access.
    if (!expr.containsOfClass(FieldAccess.class)) {
      return expr;
    }
    JavaExpressionConverter converter =
        new JavaExpressionConverter() {
          @Override
          protected JavaExpression visitFieldAccess(FieldAccess fieldAccess, Void unused) {
            return MustCallConsistencyAnalyzer.qualifierOfQualifiedSuper(fieldAccess) != null
                ? MustCallConsistencyAnalyzer.superToThisOfEnclosingClass(fieldAccess, path)
                : super.visitFieldAccess(fieldAccess, unused);
          }
        };
    return converter.convert(expr);
  }

  @Override
  public TransferResult<AccumulationValue, AccumulationStore> visitObjectCreation(
      ObjectCreationNode node, TransferInput<AccumulationValue, AccumulationStore> input) {
    TransferResult<AccumulationValue, AccumulationStore> result =
        super.visitObjectCreation(node, input);
    updateStoreWithTempVar(result, node);
    return result;
  }

  /**
   * This method either creates or looks up the temp var t for node, and then updates the store to
   * give t the same type as node. Temporary variables are supported for expressions throughout this
   * checker (and the Must Call Checker) to enable refinement of their types. See the documentation
   * of {@link MustCallConsistencyAnalyzer} for more details.
   *
   * @param node the node to be assigned to a temporary variable
   * @param result the transfer result containing the store to be modified
   */
  public void updateStoreWithTempVar(
      TransferResult<AccumulationValue, AccumulationStore> result, Node node) {
    // If the node is a void method invocation then do not create temp vars for it.
    if (node instanceof MethodInvocationNode) {
      MethodInvocationTree methodInvocationTree = (MethodInvocationTree) node.getTree();
      ExecutableElement executableElement = TreeUtils.elementFromUse(methodInvocationTree);
      if (ElementUtils.getType(executableElement).getKind() == TypeKind.VOID) {
        return;
      }
    }
    // Must-call obligations on primitives are not supported.
    if (!TypesUtils.isPrimitiveOrBoxed(node.getType())) {
      MustCallAnnotatedTypeFactory mcAtf =
          rlTypeFactory.getTypeFactoryOfSubchecker(MustCallChecker.class);
      LocalVariableNode temp = mcAtf.getTempVar(node);
      if (temp != null) {
        rlTypeFactory.addTempVar(temp, node.getTree());
        JavaExpression localExp = JavaExpression.fromNode(temp);
        AnnotationMirror anm =
            rlTypeFactory
                .getAnnotatedType(node.getTree())
                .getPrimaryAnnotationInHierarchy(rlTypeFactory.top);
        if (anm == null) {
          anm = rlTypeFactory.top;
        }
        insertIntoStores(result, localExp, anm);
      }
    }
  }
}
