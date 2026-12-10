package org.checkerframework.checker.collectionownership;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodInvocationTree;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.VariableElement;
import org.checkerframework.checker.resourceleak.ResourceLeakUtils;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsAnnotatedTypeFactory;
import org.checkerframework.common.accumulation.AccumulationStore;
import org.checkerframework.common.accumulation.AccumulationValue;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;

/**
 * Matches calls to {@code Iterable.forEach} on a resource collection, and computes the methods that
 * the action definitely calls on every element.
 */
final class ForEachDisposalLoopMatcher {

  /** The CO type factory used for collection-ownership queries. */
  private final CollectionOwnershipAnnotatedTypeFactory coAtf;

  /**
   * Creates a matcher for {@code forEach} disposal loops.
   *
   * @param coAtf the CO type factory
   */
  ForEachDisposalLoopMatcher(CollectionOwnershipAnnotatedTypeFactory coAtf) {
    this.coAtf = coAtf;
  }

  /**
   * Returns the methods that the action of a {@code forEach} call definitely calls on every
   * element.
   *
   * @param tree an {@code Iterable.forEach} invocation
   * @return the methods that the action definitely calls on every element, as a Called Methods type
   */
  AnnotationMirror getCalledMethods(MethodInvocationTree tree) {
    RLCCalledMethodsAnnotatedTypeFactory rlAtf =
        ResourceLeakUtils.getRLCCalledMethodsAnnotatedTypeFactory(coAtf);
    ExpressionTree receiver = TreeUtils.getReceiverTree(tree);
    if (receiver == null || !coAtf.isResourceCollection(receiver)) {
      return rlAtf.top;
    }
    ExpressionTree action = TreeUtils.withoutParens(tree.getArguments().get(0));
    if (action instanceof MemberReferenceTree reference
        && TreeUtils.MemberReferenceKind.getMemberReferenceKind(reference).isUnbound()) {
      // forEach(Resource::close) calls close() on each element.
      return rlAtf.createCalledMethods(reference.getName().toString());
    }
    if (!(action instanceof LambdaExpressionTree lambda)) {
      return rlAtf.top;
    }
    VariableElement parameter = TreeUtils.elementFromDeclaration(lambda.getParameters().get(0));
    assert parameter != null : "@AssumeAssertion(nullness): a lambda parameter has an element";
    // The body must not reassign the parameter.
    if (!ElementUtils.isEffectivelyFinal(parameter)) {
      return rlAtf.top;
    }
    ControlFlowGraph cfg = coAtf.getSharedCFGForTree(lambda.getBody());
    if (cfg == null
        || !new DisposalLoopBodyScanner(receiver, coAtf, cfg).accepts(lambda.getBody())) {
      return rlAtf.top;
    }
    AccumulationStore exitStore = rlAtf.getRegularExitStore(lambda.getBody());
    if (exitStore == null) {
      return rlAtf.top;
    }
    AccumulationValue value = exitStore.getValue(new LocalVariable(parameter));
    if (value == null) {
      return rlAtf.top;
    }
    AnnotationMirror calledMethods = rlAtf.getCalledMethodsQualifier(value);
    // Bottom means that no regular exit of the action is reachable, or that the parameter is null
    // on every path to one. In neither case does the action dispose of the elements.
    return AnnotationUtils.areSame(calledMethods, rlAtf.bottom) ? rlAtf.top : calledMethods;
  }
}
