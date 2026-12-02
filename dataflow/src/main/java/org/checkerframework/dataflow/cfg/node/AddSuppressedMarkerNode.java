package org.checkerframework.dataflow.cfg.node;

import com.sun.source.tree.Tree;
import javax.lang.model.util.Types;

/**
 * A MarkerNode that models the call to {@link Throwable#addSuppressed} in the synthetic finally
 * block of a try-with-resources statement. The statement makes that call when an exception (the
 * primary exception) is pending as the statement closes a resource and {@code close()} throws an
 * exception. The call passes the exception that {@code close()} threw to {@code addSuppressed} on
 * the primary exception, so that it does not propagate (JLS 14.20.3.1).
 *
 * <p>The only exceptional edge of this node, if any, is labeled {@code IllegalArgumentException}.
 * {@code addSuppressed} throws that exception if {@code close()} threw the primary exception
 * itself, which a program does only if a resource rethrows an exception that it has stored. An
 * analysis that treats that edge as infeasible can recognize it by the class of this node.
 */
public class AddSuppressedMarkerNode extends MarkerNode {

  /**
   * Creates an AddSuppressedMarkerNode.
   *
   * @param tree the resource declaration, or the variable or field that is the resource
   * @param message the message of this marker; used for diagnostics
   * @param types the type utilities
   */
  public AddSuppressedMarkerNode(Tree tree, String message, Types types) {
    super(tree, message, types);
  }
}
