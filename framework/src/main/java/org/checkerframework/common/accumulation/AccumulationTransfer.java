package org.checkerframework.common.accumulation;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.TypeKind;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
import org.checkerframework.dataflow.expression.FormalParameter;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.dataflow.expression.ViewpointAdaptJavaExpression;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFAbstractTransfer;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.plumelib.util.CollectionsP;

/**
 * The default transfer function for an accumulation checker.
 *
 * <p>Subclasses should call the {@link #accumulate(Node, TransferResult, String...) accumulate}
 * method to add a string to the estimate at a particular program point.
 */
public class AccumulationTransfer
    extends CFAbstractTransfer<AccumulationValue, AccumulationStore, AccumulationTransfer> {

  /** The type factory. */
  protected final AccumulationAnnotatedTypeFactory atypeFactory;

  /**
   * Builds a new AccumulationTransfer for the given analysis.
   *
   * @param analysis the analysis
   */
  public AccumulationTransfer(AccumulationAnalysis analysis) {
    super(analysis);
    atypeFactory = (AccumulationAnnotatedTypeFactory) analysis.getTypeFactory();
  }

  /**
   * {@inheritDoc}
   *
   * <p>Every caller passes the value from the type factory (such as a declared type) as {@code
   * value1} and the value from the store as {@code value2}, except that for a boxing or unboxing
   * conversion, {@link #visitMethodInvocation} also passes the value being converted as {@code
   * value1} and the conversion method's own value as {@code value2}. In that case, if the value
   * being converted is a predicate, this implementation returns the conversion method's value, so
   * the conversion does not preserve the predicate. A predicate describes a value at a particular
   * time, and accumulating values into the value can falsify it. For example, after {@code b} is
   * accumulated into a variable whose declared type is {@code "a && !b"}, the store holds {@code "b
   * && (a)"}, which is incomparable to the declared type. Therefore, if the two values are
   * incomparable and either contains a predicate, this implementation returns the value from the
   * store.
   *
   * <p>Likewise, if the value from the type factory is a predicate and the value from the store has
   * an annotation, then this implementation returns the value from the store, even if the predicate
   * is stronger. The store might have weakened the predicate because values might have been
   * accumulated that the predicate does not account for; see {@link #forgetNegativeFactsInStore}.
   * For example, if the declared type is {@code "m && !a"} and the store holds {@code "m"} after an
   * invocation that might have accumulated {@code a}, then the declared type no longer holds.
   *
   * <p>However, if the value from the type factory is a predicate and the value from the store is a
   * non-empty accumulator that does not satisfy it, then values were accumulated into an expression
   * whose predicate was not known at the time. An example is {@code C.<@CalledMethodsPredicate("a
   * && !b") Req>id(r).b()}: the declared return type of {@code id} is a type variable, so the store
   * holds {@code CalledMethods("b")}. That accumulator is treated as saying that no other value,
   * such as {@code a}, has been accumulated, which is not justified. So, this implementation
   * returns a predicate, {@code "b"}, that says only that the accumulator's values have been
   * accumulated.
   *
   * <p>Likewise, if the two values are equivalent (each is a subtype of the other) and only the
   * value from the store is a predicate, then this implementation returns the value from the store.
   * An accumulator such as {@code CalledMethods("c")} is treated as saying that no other value has
   * been accumulated, for example when it is checked against the predicate {@code "!a"}, but the
   * equivalent predicate {@code "c"} says nothing about other values. The store holds such a
   * predicate when other values might have been accumulated; see {@link
   * #forgetNegativeFactsInStore}.
   *
   * <p>Likewise, if the value from the type factory has no annotation, as for a type variable, and
   * the value from the store is a predicate, then this implementation returns the value from the
   * store. The predicate accounts for accumulations that the upper bound does not.
   */
  @Override
  @Pure
  public @PolyNull AccumulationValue moreSpecificValue(
      @PolyNull AccumulationValue value1, @PolyNull AccumulationValue value2) {
    if (value1 == null) {
      return value2;
    }
    if (value2 == null) {
      return value1;
    }
    AnnotationMirror anno1 = annotationInHierarchy(value1);
    AnnotationMirror anno2 = annotationInHierarchy(value2);
    if (anno1 == null && anno2 != null && atypeFactory.isPredicate(anno2)) {
      return value2;
    }
    if (anno1 != null && anno2 != null && atypeFactory.isPredicate(anno1)) {
      if (atypeFactory.isAccumulatorAnnotation(anno2)
          && !atypeFactory.getAccumulatedValues(anno2).isEmpty()
          && !atypeFactory.getQualifierHierarchy().isSubtypeQualifiersOnly(anno2, anno1)) {
        return analysis
            .createSingleAnnotationValue(
                atypeFactory.accumulatorAsOpenPredicate(anno2), value2.getUnderlyingType())
            .retainingAccumulatedValuesOf(value2, Collections.emptyList());
      }
      return value2;
    }
    if (anno1 != null && anno2 != null && atypeFactory.isPredicate(anno2)) {
      QualifierHierarchy qualHierarchy = atypeFactory.getQualifierHierarchy();
      if (qualHierarchy.isSubtypeQualifiersOnly(anno1, anno2)
          && qualHierarchy.isSubtypeQualifiersOnly(anno2, anno1)) {
        return value2;
      }
    }
    AccumulationValue backup =
        (containsPredicate(value1) || containsPredicate(value2)) ? value2 : value1;
    AccumulationValue result = value1.mostSpecific(value2, backup);
    return result == null ? backup : result;
  }

  /**
   * Returns true if the given value contains a predicate annotation.
   *
   * @param value an abstract value
   * @return true if {@code value} contains a predicate annotation
   */
  @Pure
  private boolean containsPredicate(AccumulationValue value) {
    for (AnnotationMirror anno : value.getAnnotations()) {
      if (atypeFactory.isPredicate(anno)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the annotation of {@code value} in the accumulation hierarchy.
   *
   * @param value an abstract value
   * @return the annotation of {@code value} in the accumulation hierarchy, or null if it has none
   */
  @Pure
  private @Nullable AnnotationMirror annotationInHierarchy(AccumulationValue value) {
    return atypeFactory
        .getQualifierHierarchy()
        .findAnnotationInHierarchy(value.getAnnotations(), atypeFactory.top);
  }

  /**
   * Updates the estimate of how many things {@code node} has accumulated.
   *
   * <p>If the node is an invocation of a method that returns its receiver, then its receiver's type
   * will also be updated. In a chain of method calls, this process will continue backward as long
   * as each receiver is itself a receiver-returning method invocation.
   *
   * <p>For example, suppose {@code node} is the expression {@code a.b().c()}, the new value (added
   * by the accumulation analysis because of the {@code .c()} call) is "foo", and b and c return
   * their receiver. This method will directly update the estimate of {@code a.b().c()} to include
   * "foo". In addition, the estimates for the expressions {@code a.b()} and {@code a} would have
   * their estimates updated to include "foo", because c and b (respectively) return their
   * receivers. Note that due to what kind of values can be held in the store, this information is
   * lost outside the method chain. That is, the returns-receiver propagated information is lost
   * outside the expression in which the returns-receiver method invocations are nested.
   *
   * <p>As a concrete example, consider the Called Methods accumulation checker: if {@code build}
   * requires a, b, and c to be called, then {@code foo.a().b().c().build();} will typecheck (they
   * are in one fluent method chain), but {@code foo.a().b().c(); foo.build();} will not -- the
   * store does not keep the information that a, b, and c have been called outside the chain. {@code
   * foo}'s type will be {@code CalledMethods("a")}, because only {@code a()} was called directly on
   * {@code foo}. For such code to typecheck, the Called Methods accumulation checker uses an
   * additional rule: the return type of a receiver-returning method {@code rr()} is {@code
   * CalledMethods("rr")}. This rule is implemented directly in the {@link
   * org.checkerframework.framework.type.treeannotator.TreeAnnotator} subclass defined in the Called
   * Methods type factory.
   *
   * <p>If {@code node} is the receiver of a method invocation, then that invocation is the one
   * being transferred.
   *
   * @param node the node whose estimate should be expanded
   * @param result the transfer result containing the store to be modified
   * @param values the new accumulation values
   */
  public void accumulate(
      Node node, TransferResult<AccumulationValue, AccumulationStore> result, String... values) {
    accumulate(withoutReferenceCasts(node), result, 0, values);
  }

  /**
   * Returns the given node, with any enclosing reference casts removed. A cast between reference
   * types does not change which object an expression denotes, but {@link JavaExpression#fromNode}
   * cannot represent a cast. This method does not remove a cast that involves a primitive type.
   *
   * @param node a node
   * @return the node, without enclosing reference casts
   */
  protected static Node withoutReferenceCasts(Node node) {
    Node result = node;
    while (result instanceof TypeCastNode cast
        && !cast.getType().getKind().isPrimitive()
        && !cast.getOperand().getType().getKind().isPrimitive()) {
      result = cast.getOperand();
    }
    return result;
  }

  /**
   * Updates the estimate of how many things {@code node} has accumulated, and likewise for the
   * receivers of a chain of receiver-returning invocations. See {@link #accumulate(Node,
   * TransferResult, String...)}.
   *
   * @param node a node whose estimate should be expanded; it is not a reference cast
   * @param result the transfer result containing the store to be modified
   * @param invocationIndex the index of the invocation being transferred in the list of invocations
   *     whose receiver is {@code node}, directly or through a chain of method invocations, starting
   *     with the innermost. For example, when the invocation of {@code b} in {@code h.f.a().b()} is
   *     transferred, it is 0 for the node {@code h.f.a()} and 1 for the node {@code h.f}.
   * @param values the new accumulation values
   */
  protected void accumulate(
      Node node,
      TransferResult<AccumulationValue, AccumulationStore> result,
      int invocationIndex,
      String... values) {
    accumulateIntoTarget(node, result, Arrays.asList(values), invocationIndex);

    Tree tree = node.getTree();
    if (tree instanceof MethodInvocationTree mit) {
      Node receiver = ((MethodInvocationNode) node).getTarget().getReceiver();
      if (receiver != null && atypeFactory.returnsThis(mit)) {
        accumulate(withoutReferenceCasts(receiver), result, invocationIndex + 1, values);
      }
    }
  }

  /**
   * Updates the estimate of {@code node} in the then and else stores (or the regular store) of
   * {@code result} so that it includes {@code values}. Does nothing if {@code node} cannot be
   * inserted into a store, or if {@code node} might have been reassigned since it was evaluated
   * (see {@link #mightHaveBeenReassigned}).
   *
   * @param node a node whose estimate should be expanded
   * @param result the transfer result containing the store to be modified
   * @param values the new accumulation values
   * @param invocationIndex the index of the invocation being transferred; see {@link
   *     #accumulate(Node, TransferResult, int, String...)}
   */
  private void accumulateIntoTarget(
      Node node,
      TransferResult<AccumulationValue, AccumulationStore> result,
      List<String> values,
      int invocationIndex) {
    JavaExpression target = JavaExpression.fromNode(node);
    if (!CFAbstractStore.canInsertJavaExpression(target)
        || mightHaveBeenReassigned(node, target, invocationIndex)) {
      return;
    }
    AccumulationValue nodeValue = valueBeforeAccumulation(node, invocationIndex);
    if (result.containsTwoStores()) {
      updateValueAndInsertIntoStore(result.getThenStore(), target, values, nodeValue);
      updateValueAndInsertIntoStore(result.getElseStore(), target, values, nodeValue);
    } else {
      updateValueAndInsertIntoStore(result.getRegularStore(), target, values, nodeValue);
    }
  }

  /**
   * Accounts for the declared return type of the method that {@code node} invokes, if the method
   * returns its receiver. On normal return, the declared return type describes the receiver after
   * the invocation. If it is an accumulator, then this method accumulates its values into the
   * receiver (and, in a chain of receiver-returning invocations, into their receivers) in the then
   * and else stores (or the regular store) of {@code result}. If it is a predicate, then this
   * method accumulates the values that the predicate requires. In that case, the invocation might
   * also have accumulated values that the predicate does not determine; {@link
   * #forgetNegativeFactsDueToReturnType} accounts for them.
   *
   * <p>This method does not accumulate values into a receiver whose value an argument might change,
   * for example by invoking a method that assigns a field (see {@link #mightBeReplacedByArgument}):
   * the declared return type describes the original receiver. Like {@link #accumulate} and like the
   * processing of a postcondition about {@code this}, this method assumes that the invoked method
   * itself does not change the value of its receiver expression; see {@link
   * #mightHaveBeenReassigned}.
   *
   * <p>This method does not modify the exceptional stores of {@code result}, because the declared
   * return type does not hold when the invocation throws an exception.
   *
   * @param node a method invocation
   * @param result the transfer result containing the stores to be modified
   */
  protected void accumulateReturnTypeIntoReceiver(
      MethodInvocationNode node, TransferResult<AccumulationValue, AccumulationStore> result) {
    AnnotationMirror returnAnno = returnAnnotationIfReturnsReceiver(node);
    if (returnAnno == null) {
      return;
    }
    if (atypeFactory.isAccumulatorAnnotation(returnAnno)) {
      List<String> values = atypeFactory.getAccumulatedValues(returnAnno);
      if (!values.isEmpty()) {
        accumulateIntoReceivers(node, result, values, 0);
      }
    } else if (atypeFactory.isPredicate(returnAnno)) {
      // The body satisfies the predicate when it returns.  Accumulation is monotonic, so the values
      // that the predicate requires remain accumulated.
      List<String> required = new ArrayList<>(atypeFactory.requiredNames(returnAnno));
      if (!required.isEmpty()) {
        accumulateIntoReceivers(node, result, required, 0);
      }
    }
  }

  /**
   * If the method that {@code node} invokes returns its receiver and its declared return type is a
   * predicate, then the invocation might have accumulated values that the predicate does not
   * determine. In that case, this method retains only what the estimate of the receiver (and, in a
   * chain of receiver-returning invocations, of their receivers) says about values having been
   * accumulated. It then inserts the postconditions of the invoked method again, because they hold
   * after the invocation, including what they say about values not having been accumulated.
   *
   * <p>Call this method before accumulating any value due to the invocation itself: inserting a
   * postcondition, such as {@code "a || !m"}, after accumulating {@code m} would yield unjustified
   * facts, because the postcondition does not account for the invocation of {@code m} itself.
   *
   * <p>This method does not modify the exceptional stores of {@code result}.
   *
   * @param node a method invocation
   * @param result the transfer result for {@code node}, which must contain two stores; this method
   *     modifies them
   */
  protected void forgetNegativeFactsDueToReturnType(
      MethodInvocationNode node, TransferResult<AccumulationValue, AccumulationStore> result) {
    AnnotationMirror returnAnno = returnAnnotationIfReturnsReceiver(node);
    MethodInvocationTree tree = node.getTree();
    if (tree == null || returnAnno == null || !atypeFactory.isPredicate(returnAnno)) {
      return;
    }
    accumulateIntoReceivers(node, result, null, 0);
    ExecutableElement method = TreeUtils.elementFromUse(tree);
    AccumulationStore thenStore = result.getThenStore();
    AccumulationStore elseStore = result.getElseStore();
    processPostconditions(node, thenStore, method, tree);
    processPostconditions(node, elseStore, method, tree);
    processConditionalPostconditions(node, method, tree, thenStore, elseStore);
  }

  /**
   * Returns the annotation on the return type of the method that {@code node} invokes, if the
   * method returns its receiver.
   *
   * @param node a method invocation
   * @return the annotation on the return type of the invoked method, viewpoint-adapted to the type
   *     of the receiver if the declared return type has no annotation; or null if there is none or
   *     if the method does not return its receiver
   */
  private @Nullable AnnotationMirror returnAnnotationIfReturnsReceiver(MethodInvocationNode node) {
    MethodInvocationTree tree = node.getTree();
    if (tree == null || node.getTarget().getReceiver() == null || !atypeFactory.returnsThis(tree)) {
      return null;
    }
    ExecutableElement method = TreeUtils.elementFromUse(tree);
    AnnotationMirror returnAnno =
        atypeFactory
            .getAnnotatedType(method)
            .getReturnType()
            .getPrimaryAnnotationInHierarchy(atypeFactory.top);
    return returnAnno != null ? returnAnno : adaptedReturnAnnotation(tree, method);
  }

  /**
   * Returns the annotation on the return type of the method that {@code tree} invokes, viewpoint
   * adapted to the type of the receiver. This matters if the declared return type is a type
   * variable, as for {@code @This B m()} in {@code Base<B>}: for a receiver of type {@code
   * Base<@CalledMethodsPredicate("a") Impl>}, the result is {@code @CalledMethodsPredicate("a")}.
   * The result does not account for the flow-refined primary annotation of the receiver.
   *
   * @param tree a method invocation
   * @param method the method that {@code tree} invokes
   * @return the annotation on the return type of {@code method}, viewpoint-adapted to the type of
   *     the receiver of {@code tree}; or null if there is none
   */
  private @Nullable AnnotationMirror adaptedReturnAnnotation(
      MethodInvocationTree tree, ExecutableElement method) {
    AnnotatedTypeMirror receiverType = atypeFactory.getReceiverType(tree);
    if (receiverType == null
        || (receiverType.getKind() != TypeKind.DECLARED
            && receiverType.getKind() != TypeKind.TYPEVAR)) {
      return null;
    }
    return AnnotatedTypes.asMemberOf(
            atypeFactory.getProcessingEnv().getTypeUtils(), atypeFactory, receiverType, method)
        .getReturnType()
        .getPrimaryAnnotationInHierarchy(atypeFactory.top);
  }

  /**
   * Accumulates {@code values} into the receiver of {@code node}, if the invoked method returns its
   * receiver, and recursively into the receivers of a chain of receiver-returning invocations.
   * Modifies only the then and else stores (or the regular store) of {@code result}.
   *
   * @param node a method invocation
   * @param result the transfer result containing the stores to be modified
   * @param values the values to accumulate, or null if unknown values might have been accumulated
   * @param invocationIndex the index of the invocation being transferred in the list of invocations
   *     whose receiver is the receiver of {@code node}; see {@link #accumulate(Node,
   *     TransferResult, int, String...)}
   */
  private void accumulateIntoReceivers(
      MethodInvocationNode node,
      TransferResult<AccumulationValue, AccumulationStore> result,
      @Nullable List<String> values,
      int invocationIndex) {
    Node receiver = node.getTarget().getReceiver();
    MethodInvocationTree tree = node.getTree();
    if (receiver == null || tree == null || !atypeFactory.returnsThis(tree)) {
      return;
    }
    receiver = withoutReferenceCasts(receiver);
    if (values == null) {
      forgetNegativeFactsOfTarget(receiver, result, invocationIndex);
    } else if (!mightBeReplacedByArgument(receiver, invocationIndex)) {
      accumulateIntoTarget(receiver, result, values, invocationIndex);
    }
    if (receiver instanceof MethodInvocationNode receiverInvocation) {
      accumulateIntoReceivers(receiverInvocation, result, values, invocationIndex + 1);
    }
  }

  /**
   * Returns true if evaluating an argument of an invocation whose receiver is {@code node} might
   * change the value of {@code node}, including by invoking a method that assigns a field. For
   * example, in {@code h.f.b(h.swap())}, {@code swap()} might assign {@code h.f}, and then the
   * declared return type of {@code b} does not describe the new value of {@code h.f}. A method
   * cannot assign a local variable of its caller. Unlike {@link #mightHaveBeenReassigned}, which
   * {@link #accumulate} uses, this method considers method invocations in arguments.
   *
   * @param node a node into which values are being accumulated
   * @param invocationIndex the index of the invocation being transferred; see {@link
   *     #accumulate(Node, TransferResult, int, String...)}
   * @return true if evaluating an argument might change the value of {@code node}
   */
  private boolean mightBeReplacedByArgument(Node node, int invocationIndex) {
    JavaExpression target = JavaExpression.fromNode(node);
    List<MethodInvocationTree> invocations = evaluatedInvocations(node, invocationIndex);
    if (invocations == null) {
      return target.isAssignableByOtherCode();
    }
    for (MethodInvocationTree invocation : invocations) {
      if (atypeFactory.mightChangeValueOf(target, invocation.getArguments())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Replaces the estimate of {@code node} in the then and else stores (or the regular store) of
   * {@code result} by one that retains only what the estimate says about values having been
   * accumulated; see {@link #forgetNegativeFactsInStore}. Does nothing if {@code node} might have
   * been reassigned since it was evaluated (see {@link #mightHaveBeenReassigned}), because then the
   * estimate might describe a different object than the one that the method was invoked on. {@link
   * #accumulateIntoTarget} treats such a node the same way.
   *
   * @param node a node into which unknown values might have been accumulated
   * @param result the transfer result containing the stores to be modified
   * @param invocationIndex the index of the invocation being transferred; see {@link
   *     #accumulate(Node, TransferResult, int, String...)}
   */
  private void forgetNegativeFactsOfTarget(
      Node node, TransferResult<AccumulationValue, AccumulationStore> result, int invocationIndex) {
    JavaExpression target = JavaExpression.fromNode(node);
    if (!CFAbstractStore.canInsertJavaExpression(target)
        || mightHaveBeenReassigned(node, target, invocationIndex)) {
      return;
    }
    if (result.containsTwoStores()) {
      forgetNegativeFactsInStore(result.getThenStore(), target);
      forgetNegativeFactsInStore(result.getElseStore(), target);
    } else {
      forgetNegativeFactsInStore(result.getRegularStore(), target);
    }
  }

  /**
   * Replaces the estimate of {@code target} in {@code store} by a predicate that retains only what
   * the estimate says about values having been accumulated. A predicate estimate is replaced by one
   * that has no negative facts. An accumulator estimate, which is treated as saying that no other
   * value has been accumulated, is replaced by a predicate that says only that its values have been
   * accumulated; that predicate is {@code "true"} if there are no such values. Thus, if values are
   * subsequently accumulated into {@code target}, the new estimate is a predicate, which does not
   * say that no other value has been accumulated.
   *
   * <p>If {@code store} has no estimate for {@code target}, then this method uses the declared type
   * of {@code target}. It does not use the value of {@code target} before the invocation, because
   * the store might have no estimate because the invocation might have assigned {@code target}.
   *
   * <p>This method does nothing if the checker does not support predicates.
   *
   * @param store a store
   * @param target an insertable JavaExpression
   */
  protected void forgetNegativeFactsInStore(AccumulationStore store, JavaExpression target) {
    if (!atypeFactory.supportsPredicates()) {
      // Without predicates, an accumulator is never checked against a negative fact.
      return;
    }
    AccumulationValue value = store.getValue(target);
    AnnotationMirror anno =
        value == null ? atypeFactory.declaredAnnotation(target) : annotationInHierarchy(value);
    if (anno == null) {
      // For example, the type of target is a type variable.
      anno = atypeFactory.top;
    }
    AnnotationMirror positiveAnno;
    if (atypeFactory.isPredicate(anno)) {
      positiveAnno = atypeFactory.forgetNegativeFacts(anno);
    } else if (atypeFactory.isAccumulatorAnnotation(anno)) {
      positiveAnno = atypeFactory.accumulatorAsOpenPredicate(anno);
    } else {
      // The estimate is bottom.
      return;
    }
    store.replaceValue(
        target,
        analysis
            .createSingleAnnotationValue(
                positiveAnno, value == null ? target.getType() : value.getUnderlyingType())
            .retainingAccumulatedValuesOf(value, Collections.emptyList()));
  }

  /**
   * Returns the value of {@code node} before values are accumulated into it, such as the declared
   * type of a field that has no entry in the store. If the value might not account for
   * accumulations that happened after {@code node} was evaluated (see {@link #mightBeStale}), then
   * the result retains only what the value's predicate says about values having been accumulated.
   *
   * @param node a node into which values are being accumulated
   * @param invocationIndex the index of the invocation being transferred; see {@link
   *     #accumulate(Node, TransferResult, int, String...)}
   * @return the value of {@code node} before the accumulation, or null if it is not known
   */
  protected @Nullable AccumulationValue valueBeforeAccumulation(Node node, int invocationIndex) {
    AccumulationValue nodeValue = node.isLValue() ? null : analysis.getValue(node);
    if (nodeValue != null && containsPredicate(nodeValue) && mightBeStale(node, invocationIndex)) {
      nodeValue = forgetNegativeFacts(nodeValue);
    }
    return nodeValue;
  }

  /**
   * Returns the invocations whose receiver is {@code node}, directly or through a chain of method
   * invocations, starting with the innermost. For example, if {@code node} is {@code h.f} in {@code
   * h.f.a(x).b(y)}, then the result contains the invocations of {@code a} and {@code b}. Casts are
   * ignored, so the result is the same for {@code ((C) h.f).a(x).b(y)}.
   *
   * @param node a node
   * @return the invocations whose receiver is {@code node}, directly or through a chain of method
   *     invocations; or null if they cannot be determined
   */
  @SuppressWarnings("interning:not.interned") // is memberSelect the invocation's own method select?
  private @Nullable List<MethodInvocationTree> enclosingInvocations(Node node) {
    Tree tree = node.getTree();
    if (tree == null) {
      return null;
    }
    TreePath path = atypeFactory.getPath(tree);
    if (path == null) {
      return null;
    }
    List<MethodInvocationTree> result = new ArrayList<>();
    while (true) {
      path = path.getParentPath();
      while (path != null
          && (path.getLeaf() instanceof ParenthesizedTree
              || path.getLeaf() instanceof TypeCastTree)) {
        path = path.getParentPath();
      }
      if (path == null || !(path.getLeaf() instanceof MemberSelectTree)) {
        return result;
      }
      Tree memberSelect = path.getLeaf();
      path = path.getParentPath();
      if (path == null
          || !(path.getLeaf() instanceof MethodInvocationTree invocation)
          || invocation.getMethodSelect() != memberSelect) {
        return result;
      }
      result.add(invocation);
    }
  }

  /**
   * Returns the invocations whose receiver is {@code node}, directly or through a chain of method
   * invocations, up to and including the invocation being transferred. Invocations later in the
   * chain have not yet been evaluated.
   *
   * @param node a node
   * @param invocationIndex the index of the invocation being transferred; see {@link
   *     #accumulate(Node, TransferResult, int, String...)}
   * @return the invocations whose receiver is {@code node}, up to and including the invocation
   *     being transferred; or null if they cannot be determined
   */
  private @Nullable List<MethodInvocationTree> evaluatedInvocations(
      Node node, int invocationIndex) {
    List<MethodInvocationTree> invocations = enclosingInvocations(node);
    if (invocations == null) {
      return null;
    }
    return invocations.subList(0, Math.min(invocations.size(), invocationIndex + 1));
  }

  /**
   * Returns true if values might have been accumulated into {@code node} after it was evaluated and
   * before the accumulation that {@link #accumulate} performs. That is the case if {@code node} is
   * the receiver of a method invocation (or of a chain of method invocations) and evaluating an
   * argument might invoke a method. For example, in {@code h.f.b(h.f.a())}, the value of the node
   * {@code h.f} does not reflect that {@code a()} is called on {@code h.f}. It is also the case if
   * the invocation being transferred is not the innermost one in a chain of invocations whose
   * receiver is {@code node}. For example, when the invocation of {@code b} in {@code h.f.a().b()}
   * is transferred, the value of the node {@code h.f} does not reflect that {@code a()} has been
   * called on {@code h.f}.
   *
   * @param node a node into which values are being accumulated
   * @param invocationIndex the index of the invocation being transferred; see {@link
   *     #accumulate(Node, TransferResult, int, String...)}
   * @return true if the value of {@code node} might not account for accumulations that happened
   *     after {@code node} was evaluated
   */
  private boolean mightBeStale(Node node, int invocationIndex) {
    if (invocationIndex > 0) {
      // Earlier invocations in the chain have been accumulated into node.
      return true;
    }
    List<MethodInvocationTree> invocations = evaluatedInvocations(node, invocationIndex);
    if (invocations == null) {
      // The enclosing invocation cannot be determined.
      return true;
    }
    for (MethodInvocationTree invocation : invocations) {
      if (AccumulationAnnotatedTypeFactory.mightInvokeMethod(invocation.getArguments())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if {@code target} might denote a different object than {@code node} did when it
   * was evaluated. That is the case if {@code node} is the receiver of a method invocation (or of a
   * chain of method invocations, up to and including the invocation being transferred) and an
   * argument contains an assignment that might change the value of {@code target}. For example, in
   * {@code r.b(r = s)}, the method is invoked on the original value of {@code r}, but afterward
   * {@code r} denotes the value of {@code s}. In that case, the store's estimate for {@code target}
   * must not record the accumulation. By contrast, when the invocation of {@code a} in {@code
   * r.a().b(r = s)} is transferred, the assignment has not yet been evaluated.
   *
   * <p>This method does not consider whether a method invocation in an argument might change the
   * value of a field, as in {@code h.f.b(h.f.a())}. The accumulation analysis likewise assumes that
   * the invoked method itself does not change the value of its receiver expression: after {@code
   * h.f.b()}, the store records that {@code b} has been accumulated into {@code h.f}.
   *
   * @param node a node into which values are being accumulated
   * @param target the JavaExpression for {@code node}
   * @param invocationIndex the index of the invocation being transferred; see {@link
   *     #accumulate(Node, TransferResult, int, String...)}
   * @return true if {@code target} might denote a different object than {@code node} did
   */
  protected boolean mightHaveBeenReassigned(Node node, JavaExpression target, int invocationIndex) {
    List<MethodInvocationTree> invocations = evaluatedInvocations(node, invocationIndex);
    if (invocations == null) {
      return false;
    }
    for (MethodInvocationTree invocation : invocations) {
      if (atypeFactory.mightAssignTo(target, invocation.getArguments())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns a value that retains only what the predicates in {@code value} say about values having
   * been accumulated. The result also retains the set of accumulated values of {@code value}, if
   * any.
   *
   * @param value an abstract value that contains a predicate
   * @return a value that contains no negative facts
   */
  private AccumulationValue forgetNegativeFacts(AccumulationValue value) {
    for (AnnotationMirror anno : value.getAnnotations()) {
      if (atypeFactory.isPredicate(anno)) {
        return analysis
            .createSingleAnnotationValue(
                atypeFactory.forgetNegativeFacts(anno), value.getUnderlyingType())
            .retainingAccumulatedValuesOf(value, Collections.emptyList());
      }
    }
    return value;
  }

  /**
   * {@inheritDoc}
   *
   * <p>If {@code invocationNode} is a method invocation, then {@link
   * #processConditionalPostconditions} must be called afterward, on {@code store} and on a copy of
   * it, unless {@code store} is subsequently used only to look up values.
   */
  @Override
  protected void processPostconditions(
      Node invocationNode,
      AccumulationStore store,
      ExecutableElement executableElement,
      @Nullable ExpressionTree invocationTree) {
    store.startPostconditions();
    super.processPostconditions(invocationNode, store, executableElement, invocationTree);
    if (!(invocationNode instanceof MethodInvocationNode)) {
      // An object creation has no conditional postconditions.
      store.finishPostconditions();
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
    thenStore.finishPostconditions();
    elseStore.finishPostconditions();
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation ignores a reference cast of the receiver or of an argument, because it
   * does not change which object the expression denotes. For example, a postcondition about {@code
   * this} applies to {@code r} in {@code ((C) r).b()}.
   *
   * <p>This implementation also treats {@code super} in {@code expressionString} as {@code this}.
   * They denote the same object.
   *
   * <p>Like {@link JavaExpression#atMethodInvocation(MethodInvocationNode)}, this implementation
   * adapts the callee's {@code this} to the caller's {@code this} if the receiver is {@code super}.
   * The type of the resulting {@code this} is the class that encloses the invocation, not its
   * superclass, because the superclass might also be the class of an enclosing object.
   */
  @Override
  protected JavaExpression postconditionExpressionAtInvocation(
      String expressionString, MethodInvocationNode invocationNode)
      throws JavaExpressionParseException {
    JavaExpression declaredExpr =
        JavaExpression.superToThisExceptCallReceivers(
            StringToJavaExpression.atMethodDecl(
                expressionString,
                invocationNode.getTarget().getMethod(),
                atypeFactory.getChecker()));
    if (declaredExpr.containsOfClass(SuperReference.class)) {
      // The expression contains a call such as `super.m()`, which invokes the superclass's `m`
      // directly.  No expression at the call site denotes its result.
      return new Unknown(declaredExpr.getType(), expressionString);
    }
    JavaExpression receiver =
        JavaExpression.fromNode(withoutReferenceCasts(invocationNode.getTarget().getReceiver()));
    if (receiver instanceof SuperReference) {
      ClassTree enclosingClass = TreePathUtil.enclosingClass(invocationNode.getTreePath());
      receiver =
          new ThisReference(
              enclosingClass == null ? receiver.getType() : TreeUtils.typeOf(enclosingClass));
    }
    List<JavaExpression> arguments =
        CollectionsP.mapList(
            (Node argument) -> JavaExpression.fromNode(withoutReferenceCasts(argument)),
            invocationNode.getArguments());
    return ViewpointAdaptJavaExpression.viewpointAdapt(declaredExpr, receiver, arguments);
  }

  /**
   * {@inheritDoc}
   *
   * <p>A postcondition is about the values of the receiver and arguments when the method was
   * invoked, but every other part of it, such as a field access, is evaluated when the method
   * returns, after the arguments have been evaluated. Therefore, this implementation returns true
   * if the postcondition's expression, as written at the declaration of the invoked method,
   * contains {@code this} or a formal parameter such as {@code #1}, and an argument that is
   * evaluated after the corresponding receiver or argument contains an assignment that might change
   * its value. For example, in {@code r.b(r = s)}, a postcondition about {@code this} describes the
   * original value of {@code r}; and in {@code ensureB(r, r = s)}, a postcondition about {@code #1}
   * describes the original value of {@code r}. By contrast, in {@code ensureB(r = s, r)}, a
   * postcondition about {@code #2} describes the value of {@code r} after the assignment, which
   * {@code r} still denotes; and in {@code h.b(h.f = s)}, a postcondition about {@code this.f}
   * describes the value of {@code h.f} when {@code b} returns, which is the value of {@code s}. An
   * assignment to a receiver or argument that the postcondition does not refer to is irrelevant,
   * even if it is syntactically part of {@code expr}: {@code r = t} is irrelevant to a
   * postcondition about {@code this.f} in {@code h.b(r, r = t)}, and {@code h.f = s} is irrelevant
   * to a postcondition about {@code this.f} in {@code h.b(h.f, h.f = s)}.
   *
   * <p>Unlike {@link #mightHaveBeenReassigned}, this method also considers whether a method or
   * constructor invocation in a later argument might change the value of a captured field, as in
   * {@code ensureB(h.f, h.swap())}, where {@code swap()} might assign {@code h.f} after its
   * original value has been passed. Like {@link #mightHaveBeenReassigned}, this method does not
   * consider whether the invoked method itself changes the value of an expression.
   */
  @Override
  protected boolean postconditionExpressionMightHaveBeenReassigned(
      JavaExpression expr, String expressionString, @Nullable ExpressionTree invocationTree) {
    List<? extends ExpressionTree> arguments;
    ExpressionTree receiver;
    ExecutableElement method;
    if (invocationTree instanceof MethodInvocationTree invocation) {
      arguments = invocation.getArguments();
      receiver = TreeUtils.getReceiverTree(invocation.getMethodSelect());
      method = TreeUtils.elementFromUse(invocation);
    } else if (invocationTree instanceof NewClassTree newClass) {
      arguments = newClass.getArguments();
      receiver = null;
      // For an anonymous class, the contract is written on the super constructor.
      method = TreeUtils.getSuperConstructor(newClass);
    } else {
      return false;
    }
    if (!atypeFactory.mightChangeValueOf(expr, arguments)) {
      return false;
    }
    // The postcondition's expression as written at the declaration of the invoked method.  It says
    // which parts of expr come from the receiver and from which arguments.
    JavaExpression declaredExpr;
    try {
      declaredExpr =
          StringToJavaExpression.atMethodDecl(expressionString, method, atypeFactory.getChecker());
    } catch (JavaExpressionParseException e) {
      // The parse at the call site succeeded, so this should not happen.  Be conservative.
      return true;
    }
    // The receiver is evaluated before every argument.
    if (receiver != null
        && (declaredExpr.containsOfClass(ThisReference.class)
            || declaredExpr.containsOfClass(SuperReference.class))
        && capturedValueMightChange(receiver, arguments)) {
      return true;
    }
    // The value of an argument is captured when its evaluation completes, before the later
    // arguments are evaluated.
    boolean isVarargsCall = TreeUtils.isVarargsCall(invocationTree);
    int numParams = method.getParameters().size();
    for (int index : formalParameterIndices(declaredExpr)) {
      // A formal parameter's index is 1-based.
      int argIndex = index - 1;
      if (argIndex < 0 || argIndex >= arguments.size()) {
        continue;
      }
      if (isVarargsCall && argIndex >= numParams - 1) {
        // The formal parameter is the varargs array, which is created after its elements are
        // evaluated, and which no argument can reassign.
        continue;
      }
      if (capturedValueMightChange(
          arguments.get(argIndex), arguments.subList(argIndex + 1, arguments.size()))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the indices of the formal parameters that {@code expr} contains.
   *
   * @param expr an expression, parsed at a method declaration
   * @return the 1-based indices of the formal parameters, such as {@code #1}, in {@code expr}
   */
  private static Set<Integer> formalParameterIndices(JavaExpression expr) {
    Set<Integer> result = new TreeSet<>();
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitFormalParameter(FormalParameter parameterExpr, Void unused) {
        result.add(parameterExpr.getIndex());
        return super.visitFormalParameter(parameterExpr, unused);
      }
    }.scan(expr, null);
    return result;
  }

  /**
   * Returns true if evaluating {@code laterTrees} might change the value of {@code capturedTree},
   * by an assignment or by a method or constructor invocation that might assign a field.
   *
   * @param capturedTree the receiver or an argument of an invocation
   * @param laterTrees the arguments of the invocation that are evaluated after {@code capturedTree}
   * @return true if evaluating {@code laterTrees} might change the value of {@code capturedTree}
   */
  private boolean capturedValueMightChange(
      ExpressionTree capturedTree, List<? extends ExpressionTree> laterTrees) {
    if (laterTrees.isEmpty()) {
      return false;
    }
    // A cast does not change which object the expression denotes.
    JavaExpression captured =
        JavaExpression.fromTree(TreeUtils.withoutParensOrReferenceCasts(capturedTree));
    return atypeFactory.mightChangeValueOf(captured, laterTrees);
  }

  /**
   * Updates {@code target} in {@code store} so that {@code store}'s estimate includes the
   * newly-accumulated values in {@code values}. If dataflow has already recorded information about
   * the target, this method fetches it and integrates it into the list of values in the new
   * annotation.
   *
   * <p>This method is equivalent to {@link #updateValueAndInsertIntoStore(AccumulationStore,
   * JavaExpression, List, AccumulationValue)} with a null {@code nodeValue}. This class calls the
   * four-argument overload, not this one, so a subclass that customizes how a store is updated
   * should override the four-argument overload.
   *
   * @param store a store
   * @param target an insertable JavaExpression ({@code canInsertJavaExpression(target)} should have
   *     returned true)
   * @param values a list of newly-accumulated values
   * @deprecated use {@link #updateValueAndInsertIntoStore(AccumulationStore, JavaExpression, List,
   *     AccumulationValue)}, and override it rather than this method
   */
  @Deprecated // 2026-12-26
  protected void updateValueAndInsertIntoStore(
      AccumulationStore store, JavaExpression target, List<String> values) {
    updateValueAndInsertIntoStore(store, target, values, null);
  }

  /**
   * Updates {@code target} in {@code store} so that {@code store}'s estimate includes the
   * newly-accumulated values in {@code values}. If dataflow has already recorded information about
   * the target, this method fetches it and integrates it into the list of values in the new
   * annotation.
   *
   * <p>If {@code store} has no information about the target and the target's declared type is a
   * predicate, then the new estimate is the result of accumulating {@code values} into the declared
   * predicate. Otherwise, the declared predicate would be replaced by an accumulator that might not
   * satisfy it. This method does not use {@code nodeValue} as the starting point: the store might
   * have no information about a field because the invocation removed it, and then the invocation
   * might have assigned the field, so {@code nodeValue}, which can be more precise than the
   * declared type, might not describe the field's new value. If {@code nodeValue} is not the
   * declared predicate, then values might have been accumulated that the declared predicate does
   * not account for, so the new estimate uses only what the declared predicate says about values
   * having been accumulated.
   *
   * @param store a store
   * @param target an insertable JavaExpression ({@code canInsertJavaExpression(target)} should have
   *     returned true)
   * @param values a list of newly-accumulated values
   * @param nodeValue the value of the target before the accumulation, or null if it is not known
   */
  protected void updateValueAndInsertIntoStore(
      AccumulationStore store,
      JavaExpression target,
      List<String> values,
      @Nullable AccumulationValue nodeValue) {
    // Make a modifiable copy of the list.
    List<String> valuesAsList = new ArrayList<>(values);
    AccumulationValue flowValue = store.getValue(target);
    if (flowValue == null) {
      AnnotationMirror declaredAnno = atypeFactory.declaredAnnotation(target);
      if (declaredAnno != null && atypeFactory.isPredicate(declaredAnno)) {
        AnnotationMirror nodeAnno = nodeValue == null ? null : annotationInHierarchy(nodeValue);
        AnnotationMirror seed =
            nodeAnno != null && AnnotationUtils.areSame(nodeAnno, declaredAnno)
                ? declaredAnno
                : atypeFactory.forgetNegativeFacts(declaredAnno);
        store.replaceValue(target, atypeFactory.accumulateIntoPredicate(seed, values));
        return;
      }
    }
    if (flowValue != null) {
      Set<String> accumulatedValues = flowValue.getAccumulatedValues();
      AnnotationMirrorSet flowAnnos = flowValue.getAnnotations();
      assert flowAnnos.size() <= 1;
      for (AnnotationMirror anno : flowAnnos) {
        if (atypeFactory.isPredicate(anno)) {
          // The predicate describes the value before the accumulation, so the new value is not
          // necessarily a refinement of it.  Replace it rather than combining with it.  The values
          // in the set, if any, have also been accumulated.  This must happen even if the value
          // has a set:  inserting an accumulator would conjoin it with the predicate.  The new
          // value retains the set, which can contain values that a predicate cannot express.
          if (accumulatedValues != null) {
            valuesAsList = CollectionsP.concatenate(valuesAsList, accumulatedValues);
          }
          AnnotationMirror newPredicate = atypeFactory.accumulateIntoPredicate(anno, valuesAsList);
          AccumulationValue newValue =
              analysis
                  .createSingleAnnotationValue(newPredicate, target.getType())
                  .retainingAccumulatedValuesOf(flowValue, values);
          // For a nondeterministic expression, such as an invocation of a method that is not
          // deterministic, replaceValue clears the estimate and declines to insert the new one.
          // The store has an estimate for such an expression only because a postcondition, which
          // describes one evaluation of the expression, permitted nondeterminism.  A later
          // evaluation of the expression reads the store, and it might yield a different object,
          // so the estimate must not be extended with the values accumulated here.
          store.replaceValue(target, newValue);
          return;
        }
      }
      if (accumulatedValues != null) {
        valuesAsList = CollectionsP.concatenate(valuesAsList, accumulatedValues);
      } else {
        for (AnnotationMirror anno : flowAnnos) {
          if (atypeFactory.isAccumulatorAnnotation(anno)) {
            List<String> oldFlowValues = atypeFactory.getAccumulatedValues(anno);
            if (!oldFlowValues.isEmpty()) {
              // getAccumulatedValues returns a new list, so this code can modify it.
              oldFlowValues.addAll(valuesAsList);
              valuesAsList = oldFlowValues;
            }
          }
        }
      }
    }
    AnnotationMirror newAnno = atypeFactory.createAccumulatorAnnotation(valuesAsList);
    store.insertValue(target, newAnno);
  }
}
