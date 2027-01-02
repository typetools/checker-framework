package org.checkerframework.checker.rlccalledmethods;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import org.checkerframework.checker.calledmethods.CalledMethodsTransfer;
import org.checkerframework.checker.calledmethods.EnsuresCalledMethodOnExceptionContract;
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
import org.checkerframework.dataflow.expression.ViewpointAdaptJavaExpression;
import org.checkerframework.framework.util.Contract;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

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
    // As in `accumulate`, retain the entry if an argument might have reassigned the receiver,
    // because then nothing about the receiver is added to the store.
    Node receiverNode = withoutReferenceCasts(node.getTarget().getReceiver());
    if (JavaExpression.fromNode(receiverNode) instanceof FieldAccess target
        && !mightHaveBeenReassigned(receiverNode, target, 0)) {
      if (input.containsTwoStores()) {
        discardOtherEnclosingObject(input.getThenStore(), target, receiverNode);
        discardOtherEnclosingObject(input.getElseStore(), target, receiverNode);
      } else {
        discardOtherEnclosingObject(input.getRegularStore(), target, receiverNode);
      }
    }

    // Do this before the call to super, so that it discards the facts from before the invocation
    // but
    // retains the invoked method's postconditions.
    List<JavaExpression> resetTargets =
        rlTypeFactory.canCreateObligations()
            ? CreatesMustCallForToJavaExpression.getCreatesMustCallForExpressionsAtInvocation(
                node, rlTypeFactory, rlTypeFactory)
            : Collections.emptyList();
    for (JavaExpression resetTarget : resetTargets) {
      if (input.containsTwoStores()) {
        discardFieldsOf(input.getThenStore(), resetTarget, node.getTreePath());
        discardFieldsOf(input.getElseStore(), resetTarget, node.getTreePath());
      } else {
        discardFieldsOf(input.getRegularStore(), resetTarget, node.getTreePath());
      }
    }
    List<JavaExpression> enclosingObjectTargets =
        resetTargets.isEmpty() ? Collections.emptyList() : enclosingObjectTargets(node);
    for (JavaExpression target : enclosingObjectTargets) {
      if (input.containsTwoStores()) {
        discardFieldsOfAliases(input.getThenStore(), target);
        discardFieldsOfAliases(input.getElseStore(), target);
      } else {
        discardFieldsOfAliases(input.getRegularStore(), target);
      }
    }

    TransferResult<AccumulationValue, AccumulationStore> result =
        super.visitMethodInvocation(node, input);

    handleCreatesMustCallFor(node, resetTargets, enclosingObjectTargets, result);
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
    if (hasValueForOtherEnclosingObject(store, target, node)) {
      store.clearValue(target);
    }
  }

  /**
   * Returns true if the store's entry for {@code target} was recorded for the same field of a
   * different enclosing object. See {@link #discardOtherEnclosingObject}.
   *
   * @param store a store
   * @param target a field access
   * @param node a node in the code that is being analyzed
   * @return true if the store's entry for {@code target} is about a different enclosing object;
   *     false if it is not, or if there is no such entry
   */
  private boolean hasValueForOtherEnclosingObject(
      AccumulationStore store, FieldAccess target, Node node) {
    if (store.getFieldValue(target) == null) {
      return false;
    }
    for (FieldAccess key : store.getFieldValues().keySet()) {
      if (key.equals(target)) {
        TypeElement targetClass = thisClass(target, node);
        TypeElement keyClass = thisClass(key, node);
        // The type of a `this` in a store might be a supertype of the class whose `this` it is, so
        // a difference in type matters only if one class encloses the other.
        return isNestedIn(keyClass, targetClass) || isNestedIn(targetClass, keyClass);
      }
    }
    return false;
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
    return refersToEnclosingObject(declaredExpr, method);
  }

  /**
   * Returns true if {@code declaredExpr} contains a {@code this}, such as {@code Outer.this}, that
   * denotes an enclosing object of the receiver of {@code method}.
   *
   * @param declaredExpr an expression, parsed at the declaration of {@code method}
   * @param method a method
   * @return true if {@code declaredExpr} refers to an enclosing object of the receiver of {@code
   *     method}
   */
  private static boolean refersToEnclosingObject(
      JavaExpression declaredExpr, ExecutableElement method) {
    ThisReference declaredThis = declaredExpr.containedOfClass(ThisReference.class);
    return declaredThis != null
        && !Objects.equals(
            TypesUtils.getTypeElement(declaredThis.getType()),
            ElementUtils.enclosingTypeElement(method));
  }

  @Override
  protected void processPostconditions(
      Node invocationNode,
      AccumulationStore store,
      ExecutableElement executableElement,
      @Nullable ExpressionTree invocationTree) {
    super.processPostconditions(invocationNode, store, executableElement, invocationTree);
    if (invocationNode instanceof MethodInvocationNode invocation) {
      for (Contract postcondition :
          rlTypeFactory.getContractsFromMethod().getPostconditions(executableElement)) {
        insertPostconditionAboutEnclosingObject(invocation, postcondition, store);
      }
    }
  }

  @Override
  protected void processConditionalPostconditions(
      MethodInvocationNode invocationNode,
      ExecutableElement methodElement,
      @Nullable ExpressionTree invocationTree,
      AccumulationStore thenStore,
      AccumulationStore elseStore) {
    super.processConditionalPostconditions(
        invocationNode, methodElement, invocationTree, thenStore, elseStore);
    for (Contract.ConditionalPostcondition postcondition :
        rlTypeFactory.getContractsFromMethod().getConditionalPostconditions(methodElement)) {
      insertPostconditionAboutEnclosingObject(
          invocationNode, postcondition, postcondition.resultValue ? thenStore : elseStore);
    }
  }

  /**
   * If {@code postcondition} is about a field of an enclosing object of the receiver, as in
   * {@code @EnsuresCalledMethods(value = "Outer.this.f", methods = "close")}, and the enclosing
   * object is known, adds the postcondition to {@code store}. Otherwise, does nothing. {@link
   * #postconditionExpressionMightHaveBeenReassigned} prevents the superclass from adding such a
   * postcondition.
   *
   * <p>The enclosing object is known if the receiver is a {@code this} whose class declares the
   * invoked method. Then {@code Outer.this} denotes the same object at the invocation as in the
   * invoked method. If the receiver's class inherits the method, then {@code Outer.this} might
   * denote different objects in the two places.
   *
   * <p>A store has a single entry for {@code this.f} and {@code Outer.this.f}. This method does
   * nothing if that entry is about a different object than the postcondition is, because replacing
   * the entry would lose facts, and merging the postcondition into it would be unsound.
   *
   * @param invocation a method invocation
   * @param postcondition a postcondition of the invoked method
   * @param store a store, which this method side-effects
   */
  private void insertPostconditionAboutEnclosingObject(
      MethodInvocationNode invocation, Contract postcondition, AccumulationStore store) {
    FieldAccess expr = fieldOfKnownEnclosingObject(invocation, postcondition.expressionString);
    if (expr != null && !hasValueForOtherEnclosingObject(store, expr, invocation)) {
      store.insertOrRefinePermitNondeterministic(expr, postcondition.annotation);
    }
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation also handles a postcondition about a field of an enclosing object of the
   * receiver; see {@link #insertPostconditionAboutEnclosingObject}.
   */
  @Override
  protected void handleEnsuresCalledMethodsOnException(
      MethodInvocationNode node,
      ExecutableElement method,
      Map<TypeMirror, AccumulationStore> exceptionalStores) {
    super.handleEnsuresCalledMethodsOnException(node, method, exceptionalStores);
    Types types = rlTypeFactory.getProcessingEnv().getTypeUtils();
    for (EnsuresCalledMethodOnExceptionContract postcondition :
        rlTypeFactory.getExceptionalPostconditions(method)) {
      FieldAccess expr = fieldOfKnownEnclosingObject(node, postcondition.expression());
      if (expr == null) {
        continue;
      }
      AnnotationMirror calledMethod =
          rlTypeFactory.createAccumulatorAnnotation(postcondition.method());
      for (Map.Entry<TypeMirror, AccumulationStore> entry : exceptionalStores.entrySet()) {
        AccumulationStore store = entry.getValue();
        // As in the superclass, the contract covers only subtypes of Exception.
        if (types.isSubtype(entry.getKey(), javaLangExceptionType)
            && !hasValueForOtherEnclosingObject(store, expr, node)) {
          store.insertOrRefine(expr, calledMethod);
        }
      }
    }
  }

  /**
   * If a postcondition is about a field of an enclosing object of the receiver, and the enclosing
   * object is known, returns the field access at the invocation. Otherwise, returns null. See
   * {@link #insertPostconditionAboutEnclosingObject} for when the enclosing object is known.
   *
   * @param invocation a method invocation
   * @param expressionString the expression of a postcondition of the invoked method, as written at
   *     the method's declaration
   * @return the field of an enclosing object that the postcondition is about; or null if the
   *     postcondition is not about such a field, if the enclosing object is not known, or if an
   *     argument might have reassigned part of the expression
   */
  private @Nullable FieldAccess fieldOfKnownEnclosingObject(
      MethodInvocationNode invocation, String expressionString) {
    ExecutableElement method = invocation.getTarget().getMethod();
    TypeElement receiverClass =
        MustCallConsistencyAnalyzer.thisClassOfReceiver(
            invocation.getTarget().getReceiver(), invocation.getTreePath());
    if (!Objects.equals(receiverClass, ElementUtils.enclosingTypeElement(method))) {
      return null;
    }
    JavaExpression declaredExpr;
    try {
      declaredExpr =
          StringToJavaExpression.atMethodDecl(expressionString, method, rlTypeFactory.getChecker());
    } catch (JavaExpressionParseException e) {
      // The superclass issued an error.
      return null;
    }
    if (!(declaredExpr instanceof FieldAccess) || !refersToEnclosingObject(declaredExpr, method)) {
      return null;
    }
    // Do not adapt `Outer.this`, because it denotes the same object at the invocation.
    // Like `postconditionExpressionAtInvocation`, ignore a cast of an argument.
    List<JavaExpression> arguments =
        CollectionsP.mapList(
            (Node argument) -> JavaExpression.fromNode(withoutReferenceCasts(argument)),
            invocation.getArguments());
    if (!(ViewpointAdaptJavaExpression.viewpointAdapt(declaredExpr, arguments)
            instanceof FieldAccess expr)
        || super.postconditionExpressionMightHaveBeenReassigned(
            expr, expressionString, invocation.getTree())) {
      return null;
    }
    return expr;
  }

  /**
   * Returns a copy of {@code store} in which every fact about {@code field} comes from the
   * postconditions of the method that {@code invocation} invokes. That includes facts recorded for
   * an equivalent expression, such as {@code Outer.super.f} for {@code this.f}. The result does not
   * reflect any other effect of the invocation.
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
    TreePath path = invocation.getTreePath();
    // Copy the keys because the loop body side-effects the store.
    for (FieldAccess key : new ArrayList<>(result.getFieldValues().keySet())) {
      if (mightDenoteSameObject(key, field, path)) {
        result.clearValue(key);
      }
    }
    // There is no need to call processConditionalPostconditions afterward, because clients only
    // look
    // up values in the result.
    processPostconditions(
        invocation, result, invocation.getTarget().getMethod(), invocation.getTree());
    return result;
  }

  /**
   * Clears the called-methods stores, including the exceptional stores, of all information about
   * each target of the invoked method's {@code @CreatesMustCallFor} annotations.
   *
   * @param n a method invocation
   * @param targetExprs the targets of the invoked method's {@code @CreatesMustCallFor} annotations,
   *     viewpoint-adapted to {@code n}; empty if the type factory cannot create obligations
   * @param enclosingObjectTargets the result of {@link #enclosingObjectTargets} for {@code n}, or
   *     empty if {@code targetExprs} is empty
   * @param result the transfer result whose stores should be cleared of information
   */
  private void handleCreatesMustCallFor(
      MethodInvocationNode n,
      List<JavaExpression> targetExprs,
      List<JavaExpression> enclosingObjectTargets,
      TransferResult<AccumulationValue, AccumulationStore> result) {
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
    for (JavaExpression target : enclosingObjectTargets) {
      if (result.containsTwoStores()) {
        discardAliases(result.getThenStore(), target);
        discardAliases(result.getElseStore(), target);
      } else {
        discardAliases(result.getRegularStore(), target);
      }
      Map<TypeMirror, AccumulationStore> exceptionalStores = result.getExceptionalStores();
      if (exceptionalStores != null) {
        for (AccumulationStore exceptionalStore : exceptionalStores.values()) {
          discardAliases(exceptionalStore, target);
        }
      }
    }
  }

  /**
   * Returns the targets of the invoked method's {@code @CreatesMustCallFor} annotations that are,
   * or are accessed through, an enclosing object of the receiver, such as {@code Outer.this} or
   * {@code Outer.this.f}. Each {@code Outer.this} is retained rather than being replaced by the
   * receiver of the invocation.
   *
   * @param invocation a method invocation
   * @return the targets that refer to an enclosing object of the receiver
   */
  private List<JavaExpression> enclosingObjectTargets(MethodInvocationNode invocation) {
    ExecutableElement method = invocation.getTarget().getMethod();
    MustCallAnnotatedTypeFactory mcAtf =
        rlTypeFactory.getTypeFactoryOfSubchecker(MustCallChecker.class);
    List<JavaExpression> result = new ArrayList<>();
    for (String targetString :
        RLCCalledMethodsVisitor.getCreatesMustCallForValues(method, mcAtf, rlTypeFactory)) {
      JavaExpression target;
      try {
        target =
            StringToJavaExpression.atMethodDecl(targetString, method, rlTypeFactory.getChecker());
      } catch (JavaExpressionParseException e) {
        // CreatesMustCallForToJavaExpression issues an error.
        continue;
      }
      if (refersToEnclosingObject(target, method)) {
        List<JavaExpression> arguments =
            CollectionsP.mapList(JavaExpression::fromNode, invocation.getArguments());
        result.add(ViewpointAdaptJavaExpression.viewpointAdapt(target, arguments));
      }
    }
    return result;
  }

  /**
   * Removes the store's facts about every field access that might denote the same object as {@code
   * target}. For example, if {@code target} is {@code Outer.this.f}, removes the facts about {@code
   * outer.f}, where {@code outer} is a local variable that might be {@code Outer.this}. Like {@link
   * #discardFieldsOf}, replaces rather than removes a value that contradicts a predicate that is
   * the field's declared type.
   *
   * @param store a store, which this method side-effects
   * @param target an element of the result of {@link #enclosingObjectTargets}
   */
  private void discardAliases(AccumulationStore store, JavaExpression target) {
    // Copy the keys because the loop body side-effects the store.
    for (FieldAccess key : new ArrayList<>(store.getFieldValues().keySet())) {
      if (mightAliasEnclosingObjectTarget(target, key)) {
        AccumulationValue oldValue = store.getFieldValue(key);
        AccumulationValue newValue =
            oldValue == null ? null : store.newValueAfterPossibleAssignment(key, oldValue);
        store.clearValue(key);
        store.insertValuePermitNondeterministic(key, newValue);
      }
    }
  }

  /**
   * Removes the store's facts about every field that is accessed through an expression that might
   * denote the same object as {@code target}. This is like {@link #discardFieldsOf}, but for a
   * target that refers to an enclosing object of the receiver.
   *
   * @param store a store, which this method side-effects
   * @param target an element of the result of {@link #enclosingObjectTargets}
   */
  private void discardFieldsOfAliases(AccumulationStore store, JavaExpression target) {
    // Copy the keys because the loop body side-effects the store.
    for (FieldAccess key : new ArrayList<>(store.getFieldValues().keySet())) {
      if (!key.isAssignableByOtherCode()) {
        continue;
      }
      JavaExpression accessed = key;
      while (accessed instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
        accessed = fieldAccess.getReceiver();
        if (mightAliasEnclosingObjectTarget(target, accessed)) {
          AccumulationValue oldValue = store.getFieldValue(key);
          AccumulationValue newValue =
              oldValue == null ? null : store.newValueAfterPossibleAssignment(key, oldValue);
          store.clearValue(key);
          store.insertValuePermitNondeterministic(key, newValue);
          break;
        }
      }
    }
  }

  /**
   * Returns true if {@code expr} might denote the same object as {@code target}. The {@code this}
   * in {@code target} denotes an enclosing object of the receiver of an invocation, so an
   * expression might denote the same object as the {@code this} if its erased type is the same as,
   * a subtype of, or a supertype of the type of the {@code this}.
   *
   * @param target an element of the result of {@link #enclosingObjectTargets}, or a receiver within
   *     such an element
   * @param expr an expression
   * @return true if {@code expr} might denote the same object as {@code target}
   */
  private boolean mightAliasEnclosingObjectTarget(JavaExpression target, JavaExpression expr) {
    if (target instanceof FieldAccess targetField && expr instanceof FieldAccess exprField) {
      return targetField.getField().equals(exprField.getField())
          && (targetField.isStatic()
              || mightAliasEnclosingObjectTarget(
                  targetField.getReceiver(), exprField.getReceiver()));
    }
    if (target instanceof ThisReference) {
      Types types = rlTypeFactory.getProcessingEnv().getTypeUtils();
      return TypesUtils.isErasedSubtype(target.getType(), expr.getType(), types)
          || TypesUtils.isErasedSubtype(expr.getType(), target.getType(), types);
    }
    return target.equals(expr);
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
      if (!key.equals(normalizedTarget) && mightDenoteSameObject(key, target, path)) {
        store.replaceValue(key, value);
      }
    }
  }

  /**
   * Removes the store's facts about every field that is accessed through {@code object}, such as
   * {@code this.f} and {@code this.f.g} if {@code object} is {@code this}. A method that resets
   * {@code object} might assign a new value to such a field, even if the method is annotated as
   * {@code @SideEffectFree}. Retains the facts about a field access that cannot be assigned.
   *
   * <p>The method might instead not assign the field. Therefore, if the store's value contradicts a
   * predicate that is the field's declared type, this method replaces the value by the result of
   * {@link AccumulationStore#newValueAfterPossibleAssignment} rather than removing it.
   *
   * @param store a store, which this method side-effects
   * @param object an expression that a method invocation resets
   * @param path the path to the invocation
   */
  private static void discardFieldsOf(
      AccumulationStore store, JavaExpression object, TreePath path) {
    // Copy the keys because the loop body side-effects the store.
    for (FieldAccess key : new ArrayList<>(store.getFieldValues().keySet())) {
      if (!key.isAssignableByOtherCode()) {
        continue;
      }
      JavaExpression accessed = key;
      while (accessed instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
        accessed = fieldAccess.getReceiver();
        if (mightDenoteSameObject(accessed, object, path)) {
          AccumulationValue oldValue = store.getFieldValue(key);
          AccumulationValue newValue =
              oldValue == null ? null : store.newValueAfterPossibleAssignment(key, oldValue);
          store.clearValue(key);
          store.insertValuePermitNondeterministic(key, newValue);
          break;
        }
      }
    }
  }

  /**
   * Returns true if the two expressions are the same, ignoring whether each uses {@code this} or a
   * (possibly qualified) {@code super}.
   *
   * <p>This method distinguishes the {@code this} objects of different classes only if both
   * expressions use a qualified {@code super}, as in {@code Inner.super.f} and {@code
   * Outer.super.f}. The type of any other {@code this} might not be the class whose {@code this} it
   * is, so this method conservatively assumes that it might be the same object.
   *
   * @param expr1 an expression
   * @param expr2 an expression
   * @param path the path to the code that contains the expressions
   * @return true if the two expressions might denote the same object
   */
  private static boolean mightDenoteSameObject(
      JavaExpression expr1, JavaExpression expr2, TreePath path) {
    JavaExpression normalized1 = qualifiedSuperToThis(expr1, path);
    JavaExpression normalized2 = qualifiedSuperToThis(expr2, path);
    if (!JavaExpression.superToThis(normalized1).equals(JavaExpression.superToThis(normalized2))) {
      return false;
    }
    if (normalized1.equals(expr1) || normalized2.equals(expr2)) {
      // At least one of the expressions does not use a qualified `super`.
      return true;
    }
    ThisReference this1 = normalized1.containedOfClass(ThisReference.class);
    ThisReference this2 = normalized2.containedOfClass(ThisReference.class);
    if (this1 == null || this2 == null) {
      return true;
    }
    TypeElement class1 = TypesUtils.getTypeElement(this1.getType());
    TypeElement class2 = TypesUtils.getTypeElement(this2.getType());
    return !isNestedIn(class1, class2) && !isNestedIn(class2, class1);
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
