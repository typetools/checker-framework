package org.checkerframework.dataflow.cfg.block;

import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.checkerframework.checker.initialization.qual.UnknownInitialization;
import org.plumelib.util.ArraySet;

/** Base class of the {@link Block} implementation hierarchy. */
public abstract class BlockImpl implements Block {

  /** The type of this basic block. */
  protected final BlockType type;

  /** The set of predecessors. */
  protected final ArraySet<BlockImpl> predecessors;

  /** The unique ID for the next-created object. */
  private static final AtomicLong nextUid = new AtomicLong(0);

  /** The unique ID of this object. */
  private final transient long uid = nextUid.getAndIncrement();

  @Override
  public long getUid(@UnknownInitialization BlockImpl this) {
    return uid;
  }

  /**
   * Creates a new BlockImpl.
   *
   * @param type the type of this basic block
   */
  protected BlockImpl(BlockType type) {
    this.type = type;
    // Most blocks have few predecessors.
    this.predecessors = new ArraySet<>(2);
  }

  @Override
  public BlockType getType() {
    return type;
  }

  @Override
  @SuppressWarnings("unchecked") // the copy is new, so no client views it as a Set<BlockImpl>
  public Set<Block> getPredecessors() {
    // clone() copies the backing array, without the per-element duplicate check that adding the
    // elements one at a time performs. A block such as the exceptional exit can have thousands
    // of predecessors.
    return (Set<Block>) (Set<? extends Block>) predecessors.clone();
  }

  public void addPredecessor(BlockImpl pred) {
    predecessors.add(pred);
  }

  public void removePredecessor(BlockImpl pred) {
    predecessors.remove(pred);
  }
}
