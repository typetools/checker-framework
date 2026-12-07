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
   * value1} and the value from the store as {@code value2}. A predicate describes a value at a
   * particular time, and accumulating values into the value can falsify it. For example, after
   * {@code b} is accumulated into a variable whose declared type is {@code "a && !b"}, the store
   * holds {@code "b && (a)"}, which is incomparable to the declared type. Therefore, if the two
   * values are incomparable and either contains a predicate, this implementation returns the value
   * from the store.
   */
  @Override
  @Pure
  public AccumulationValue moreSpecificValue(AccumulationValue value1, AccumulationValue value2) {
    if (value1 == null) {
      return value2;
    }
    if (value2 == null) {
      return value1;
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
   * @param node the node whose estimate should be expanded
   * @param result the transfer result containing the store to be modified
   * @param values the new accumulation values
   */
  public void accumulate(
      Node node, TransferResult<AccumulationValue, AccumulationStore> result, String... values) {
    List<String> valuesAsList = Arrays.asList(values);
    JavaExpression target = JavaExpression.fromNode(node);
    if (CFAbstractStore.canInsertJavaExpression(target)) {
      // The value of the node before the accumulation, such as the declared type of a field that
      // has no entry in the store.
      AccumulationValue nodeValue = node.isLValue() ? null : analysis.getValue(node);
      if (nodeValue != null && containsPredicate(nodeValue) && mightBeStale(node)) {
        nodeValue = forgetNegativeFacts(nodeValue);
      }
      if (result.containsTwoStores()) {
        updateValueAndInsertIntoStore(result.getThenStore(), target, valuesAsList, nodeValue);
        updateValueAndInsertIntoStore(result.getElseStore(), target, valuesAsList, nodeValue);
      } else {
        updateValueAndInsertIntoStore(result.getRegularStore(), target, valuesAsList, nodeValue);
      }
    }

    Tree tree = node.getTree();
    if (tree instanceof MethodInvocationTree mit) {
      Node receiver = ((MethodInvocationNode) node).getTarget().getReceiver();
      if (receiver != null && atypeFactory.returnsThis(mit)) {
        accumulate(receiver, result, values);
      }
    }
  }

  /**
   * Returns true if values might have been accumulated into {@code node} after it was evaluated and
   * before the accumulation that {@link #accumulate} performs. That is the case if {@code node} is
   * the receiver of a method invocation (or of a chain of method invocations) and evaluating an
   * argument might invoke a method. For example, in {@code h.f.b(h.f.a())}, the value of the node
   * {@code h.f} does not reflect that {@code a()} is called on {@code h.f}.
   *
   * @param node a node into which values are being accumulated
   * @return true if the value of {@code node} might not account for accumulations that happened
   *     after {@code node} was evaluated
   */
  private boolean mightBeStale(Node node) {
    Tree tree = node.getTree();
    if (tree == null) {
      // The enclosing invocation cannot be determined.
      return true;
    }
    TreePath path = atypeFactory.getPath(tree);
    if (path == null) {
      return true;
    }
    while (true) {
      path = path.getParentPath();
      while (path != null && path.getLeaf() instanceof ParenthesizedTree) {
        path = path.getParentPath();
      }
      if (path == null || !(path.getLeaf() instanceof MemberSelectTree)) {
        return false;
      }
      Tree memberSelect = path.getLeaf();
      path = path.getParentPath();
      if (path == null
          || !(path.getLeaf() instanceof MethodInvocationTree invocation)
          || invocation.getMethodSelect() != memberSelect) {
        return false;
      }
      if (AccumulationAnnotatedTypeFactory.mightInvokeMethod(invocation.getArguments())) {
        return true;
      }
    }
  }

  /**
   * Returns a value that retains only what the predicates in {@code value} say about values having
   * been accumulated.
   *
   * @param value an abstract value that contains a predicate
   * @return a value that contains no negative facts
   */
  private AccumulationValue forgetNegativeFacts(AccumulationValue value) {
    for (AnnotationMirror anno : value.getAnnotations()) {
      if (atypeFactory.isPredicate(anno)) {
        return analysis.createSingleAnnotationValue(
            atypeFactory.forgetNegativeFacts(anno), value.getUnderlyingType());
      }
    }
    return value;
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
    updateValueAndInsertIntoStore(store, target, values, null);
  }

  /**
   * Updates {@code target} in {@code store} so that {@code store}'s estimate includes the
   * newly-accumulated values in {@code values}. If dataflow has already recorded information about
   * the target, this method fetches it and integrates it into the list of values in the new
   * annotation.
   *
   * <p>If {@code store} has no information about the target and {@code nodeValue} contains a
   * predicate, then the new estimate is the result of accumulating {@code values} into that
   * predicate. Otherwise, a predicate that described the target before the accumulation, such as
   * the declared type of a field, would be replaced by an accumulator that might not satisfy it.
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
    if (flowValue == null && nodeValue != null && containsPredicate(nodeValue)) {
      flowValue = nodeValue;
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
          // has a set:  inserting an accumulator would conjoin it with the predicate.
          if (accumulatedValues != null) {
            valuesAsList = CollectionsP.concatenate(valuesAsList, accumulatedValues);
          }
          store.replaceValue(target, atypeFactory.accumulateIntoPredicate(anno, valuesAsList));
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
              // valuesAsList cannot have its length changed -- it is backed by an
              // array -- but if oldFlowValues is not empty, it is a new, modifiable
              // list.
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
