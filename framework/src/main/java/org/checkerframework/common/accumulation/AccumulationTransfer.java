package org.checkerframework.common.accumulation;

import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFAbstractTransfer;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.javacutil.AnnotationMirrorSet;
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
   * value1} and the value from the store as {@code value2}. If the two values are equivalent (each
   * is a subtype of the other) and only the value from the store is a predicate, then this
   * implementation returns the value from the store. An accumulator such as {@code
   * CalledMethods("c")} is treated as saying that no other value has been accumulated, for example
   * when it is checked against the predicate {@code "!a"}, but the equivalent predicate {@code "c"}
   * says nothing about other values. The store holds such a predicate when other values might have
   * been accumulated; see {@link #forgetNegativeFactsInStore}.
   */
  @Override
  @Pure
  public AccumulationValue moreSpecificValue(AccumulationValue value1, AccumulationValue value2) {
    if (value1 != null && value2 != null) {
      AnnotationMirror anno1 = annotationInHierarchy(value1);
      AnnotationMirror anno2 = annotationInHierarchy(value2);
      if (anno1 != null
          && anno2 != null
          && !atypeFactory.isPredicate(anno1)
          && atypeFactory.isPredicate(anno2)) {
        QualifierHierarchy qualHierarchy = atypeFactory.getQualifierHierarchy();
        if (qualHierarchy.isSubtypeQualifiersOnly(anno1, anno2)
            && qualHierarchy.isSubtypeQualifiersOnly(anno2, anno1)) {
          return value2;
        }
      }
    }
    return super.moreSpecificValue(value1, value2);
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
    accumulate(node, result, 0, values);
  }

  /**
   * Updates the estimate of how many things {@code node} has accumulated, and likewise for the
   * receivers of a chain of receiver-returning invocations. See {@link #accumulate(Node,
   * TransferResult, String...)}.
   *
   * @param node the node whose estimate should be expanded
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
        accumulate(receiver, result, invocationIndex + 1, values);
      }
    }
  }

  /**
   * Updates the estimate of {@code node} in the then and else stores (or the regular store) of
   * {@code result} so that it includes {@code values}. Does nothing if {@code node} cannot be
   * inserted into a store. If {@code node} might have been reassigned since it was evaluated (see
   * {@link #mightHaveBeenReassigned}), then the values might or might not have been accumulated
   * into the object that {@code node} now denotes, so this method retains only what the estimate
   * says about values having been accumulated.
   *
   * @param node the node whose estimate should be expanded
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
    if (!CFAbstractStore.canInsertJavaExpression(target)) {
      return;
    }
    if (mightHaveBeenReassigned(node, target, invocationIndex)) {
      if (result.containsTwoStores()) {
        forgetNegativeFactsInStore(result.getThenStore(), target);
        forgetNegativeFactsInStore(result.getElseStore(), target);
      } else {
        forgetNegativeFactsInStore(result.getRegularStore(), target);
      }
      return;
    }
    if (result.containsTwoStores()) {
      updateValueAndInsertIntoStore(result.getThenStore(), target, values);
      updateValueAndInsertIntoStore(result.getElseStore(), target, values);
    } else {
      updateValueAndInsertIntoStore(result.getRegularStore(), target, values);
    }
  }

  /**
   * Replaces the estimate of {@code target} in {@code store} by one that retains only what the
   * estimate says about values having been accumulated. A predicate estimate is replaced by one
   * that has no negative facts. A non-empty accumulator estimate, which is treated as saying that
   * no other value has been accumulated, is replaced by a predicate that says only that its values
   * have been accumulated. If {@code store} has no estimate for {@code target}, then this method
   * does nothing.
   *
   * @param store a store
   * @param target an insertable JavaExpression
   */
  protected void forgetNegativeFactsInStore(AccumulationStore store, JavaExpression target) {
    AccumulationValue value = store.getValue(target);
    if (value == null) {
      return;
    }
    for (AnnotationMirror anno : value.getAnnotations()) {
      if (atypeFactory.isPredicate(anno)) {
        store.replaceValue(target, atypeFactory.forgetNegativeFacts(anno));
        return;
      }
    }
    for (AnnotationMirror anno : value.getAnnotations()) {
      if (atypeFactory.isAccumulatorAnnotation(anno)
          && !atypeFactory.getAccumulatedValues(anno).isEmpty()) {
        store.replaceValue(target, atypeFactory.accumulatorAsOpenPredicate(anno));
        return;
      }
    }
  }

  /**
   * Returns the invocations whose receiver is {@code node}, directly or through a chain of method
   * invocations, starting with the innermost. For example, if {@code node} is {@code h.f} in {@code
   * h.f.a(x).b(y)}, then the result contains the invocations of {@code a} and {@code b}.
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
      while (path != null && path.getLeaf() instanceof ParenthesizedTree) {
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
   * Updates {@code target} in {@code store} so that {@code store}'s estimate includes the
   * newly-accumulated values in {@code values}. If dataflow has already recorded information about
   * the target, this method fetches it and integrates it into the list of values in the new
   * annotation.
   *
   * @param store a store
   * @param target an insertable JavaExpression ({@code canInsertJavaExpression(target)} should have
   *     returned true)
   * @param values a list of newly-accumulated values
   */
  protected void updateValueAndInsertIntoStore(
      AccumulationStore store, JavaExpression target, List<String> values) {
    // Make a modifiable copy of the list.
    List<String> valuesAsList = new ArrayList<>(values);
    AccumulationValue flowValue = store.getValue(target);
    if (flowValue != null) {
      Set<String> accumulatedValues = flowValue.getAccumulatedValues();
      if (accumulatedValues != null) {
        valuesAsList = CollectionsP.concatenate(valuesAsList, accumulatedValues);
      } else {
        AnnotationMirrorSet flowAnnos = flowValue.getAnnotations();
        assert flowAnnos.size() <= 1;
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
