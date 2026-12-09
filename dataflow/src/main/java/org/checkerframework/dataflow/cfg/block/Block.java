package org.checkerframework.dataflow.cfg.block;

import java.util.List;
import java.util.Set;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.qual.Pure;
import org.plumelib.util.UniqueId;

/** Represents a basic block in a control flow graph. */
public interface Block extends UniqueId {

  /** The types of basic blocks. */
  public enum BlockType {

    /** A regular basic block. */
    REGULAR_BLOCK,

    /** A conditional basic block. */
    CONDITIONAL_BLOCK,

    /** A special basic block. */
    SPECIAL_BLOCK,

    /** A basic block that can throw an exception. */
    EXCEPTION_BLOCK,
  }

  /**
   * Returns the type of this basic block.
   *
   * @return the type of this basic block
   */
  BlockType getType();

  /**
   * Returns a new set that contains the predecessors of this basic block. The result is a copy, not
   * a view: later changes to this block's predecessors do not affect it. Thus, a client can remove
   * predecessors from this block while iterating over the result.
   *
   * @return a new set that contains the predecessors of this basic block
   */
  Set<Block> getPredecessors();

  /**
   * Returns the successors of this basic block.
   *
   * @return the successors of this basic block
   */
  Set<Block> getSuccessors();

  /**
   * Returns the nodes contained within this basic block. The list can be empty.
   *
   * <p>The following invariant holds.
   *
   * <pre>
   * forall n in getNodes() :: n.getBlock() == this
   * </pre>
   *
   * @return the nodes contained within this basic block
   */
  @Pure
  List<Node> getNodes();

  /**
   * Returns the last node of this block, or null if none.
   *
   * @return the last node of this block or {@code null}
   */
  @Nullable Node getLastNode();
}
