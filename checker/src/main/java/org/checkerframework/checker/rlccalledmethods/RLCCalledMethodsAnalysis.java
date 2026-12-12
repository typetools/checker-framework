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
   * True if the user supplied a value for the {@link
   * org.checkerframework.checker.mustcall.MustCallChecker#IGNORED_EXCEPTIONS} option, cached from
   * {@link RLCCalledMethodsChecker#hasIgnoredExceptionsOption()}.
   */
  private final boolean hasIgnoredExceptionsOption;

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
    this.hasIgnoredExceptionsOption = checker.hasIgnoredExceptionsOption();
  }

  @Override
  public boolean isIgnoredExceptionType(TypeMirror exceptionType) {
    return ignoredExceptions.contains(getTypes(), exceptionType);
  }

  /**
   * {@inheritDoc}
   *
   * <p>Unless the user supplied a value for the {@link
   * org.checkerframework.checker.mustcall.MustCallChecker#IGNORED_EXCEPTIONS} option, this
   * implementation also ignores the exceptional edges of an {@link AddSuppressedMarkerNode}.
   * Execution takes the {@code IllegalArgumentException} edge only if {@code close()} throws the
   * very exception that a try-with-resources statement is propagating, which this analysis treats
   * as infeasible, like run-time misbehavior. The {@code Error} edge represents run-time
   * misbehavior. If the user supplied a value for the option, then these edges are ignored
   * according to their exception types, like any other edge.
   */
  @Override
  public boolean isIgnoredExceptionalEdge(Node node, TypeMirror exceptionType) {
    return (node instanceof AddSuppressedMarkerNode && !hasIgnoredExceptionsOption)
        || super.isIgnoredExceptionalEdge(node, exceptionType);
  }
}
