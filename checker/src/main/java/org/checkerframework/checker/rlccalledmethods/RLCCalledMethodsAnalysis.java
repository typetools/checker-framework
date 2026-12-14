package org.checkerframework.checker.rlccalledmethods;

import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.calledmethods.CalledMethodsAnalysis;
import org.checkerframework.checker.calledmethods.CalledMethodsAnnotatedTypeFactory;
import org.checkerframework.checker.mustcall.SetOfTypes;
import org.checkerframework.dataflow.cfg.node.AddSuppressedMarkerNode;
import org.checkerframework.dataflow.cfg.node.Node;

/**
 * This variant of CFAnalysis extends the set of ignored exception types.
 *
 * @see RLCCalledMethodsChecker#getIgnoredExceptions()
 */
public class RLCCalledMethodsAnalysis extends CalledMethodsAnalysis {

  /**
   * The set of exceptions to ignore, cached from {@link
   * RLCCalledMethodsChecker#getIgnoredExceptions()}.
   */
  private final SetOfTypes ignoredExceptions;

  /**
   * True if the ignored exceptions include the default ones, cached from {@link
   * RLCCalledMethodsChecker#ignoresDefaultExceptions()}.
   */
  private final boolean ignoresDefaultExceptions;

  /**
   * Creates a new {@code RLCCalledMethodsAnalysis}.
   *
   * @param checker the checker
   * @param factory the factory
   */
  protected RLCCalledMethodsAnalysis(
      RLCCalledMethodsChecker checker, CalledMethodsAnnotatedTypeFactory factory) {
    super(checker, factory);
    this.ignoredExceptions = checker.getIgnoredExceptions();
    this.ignoresDefaultExceptions = checker.ignoresDefaultExceptions();
  }

  @Override
  public boolean isIgnoredExceptionType(TypeMirror exceptionType) {
    return ignoredExceptions.contains(getTypes(), exceptionType);
  }

  /**
   * {@inheritDoc}
   *
   * <p>If the ignored exceptions include the default ones (the user did not supply a value for the
   * {@link org.checkerframework.checker.mustcall.MustCallChecker#IGNORED_EXCEPTIONS} option, or
   * the value contains {@code default}), this implementation also ignores the exceptional edges of
   * an {@link AddSuppressedMarkerNode}. Execution takes the {@code IllegalArgumentException} edge
   * only if {@code close()} throws the very exception that a try-with-resources statement is
   * propagating, which this analysis treats as infeasible, like run-time misbehavior. The {@code
   * Error} edge represents run-time misbehavior. Otherwise, these edges are ignored according to
   * their exception types, like any other edge.
   */
  @Override
  public boolean isIgnoredExceptionalEdge(Node node, TypeMirror exceptionType) {
    return (node instanceof AddSuppressedMarkerNode && ignoresDefaultExceptions)
        || super.isIgnoredExceptionalEdge(node, exceptionType);
  }
}
