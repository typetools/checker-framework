package org.checkerframework.dataflow.cfg.builder;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.modifiability.qual.Growable;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.block.Block.BlockType;
import org.checkerframework.dataflow.cfg.block.BlockImpl;
import org.checkerframework.dataflow.cfg.block.ConditionalBlockImpl;
import org.checkerframework.dataflow.cfg.block.ExceptionBlockImpl;
import org.checkerframework.dataflow.cfg.block.RegularBlockImpl;
import org.checkerframework.dataflow.cfg.block.SingleSuccessorBlockImpl;
import org.checkerframework.javacutil.BugInCF;

/**
 * Class that performs phase three of the translation process. In particular, the following
 * degenerate cases of basic blocks are removed:
 *
 * <ol>
 *   <li>Empty regular basic blocks: These blocks will be removed and their predecessors linked
 *       directly to the successor. As an exception, a cycle of empty blocks has no successor, so
 *       this class replaces the cycle by a single empty block whose successor is itself.
 *   <li>Conditional basic blocks that have the same basic block as the 'then' and 'else' successor:
 *       The conditional basic block will be removed in this case.
 *   <li>Two consecutive, non-empty, regular basic blocks where the second block has exactly one
 *       predecessor (namely the other of the two blocks): In this case, the two blocks are merged.
 *   <li>Some basic blocks might not be reachable from the entryBlock. These basic blocks are
 *       removed, and the list of predecessors (in the doubly-linked structure of basic blocks) is
 *       adapted correctly.
 * </ol>
 *
 * Eliminating the second type of degenerate cases might introduce cases of the third problem. These
 * are also removed.
 */
public final class CFGTranslationPhaseThree {

  /** Do not instantiate. */
  private CFGTranslationPhaseThree() {
    throw new Error("Do not instantiate");
  }

  /** A simple wrapper object that holds a basic block and allows setting one of its successors. */
  protected static interface PredecessorHolder {
    /**
     * Sets the successor. An implementation must unlink the old successor before it links the new
     * one, because the new successor might be the same block as the old one.
     *
     * @param b the new successor
     */
    void setSuccessor(BlockImpl b);

    /**
     * Returns the block.
     *
     * @return the block
     */
    BlockImpl getBlock();
  }

  /**
   * Performs phase three on the control flow graph {@code cfg}.
   *
   * @param cfg the control flow graph. Ownership is transferred to this method and the caller is
   *     not allowed to read or modify {@code cfg} after the call to {@code process} any more.
   * @return the resulting control flow graph
   */
  public static ControlFlowGraph process(ControlFlowGraph cfg) {
    Set<Block> blocks = cfg.getAllBlocks();
    Set<Block> removedBlocks = new HashSet<>();

    // note: this method has to be careful when relinking basic blocks
    // to not forget to adjust the predecessors, too

    // fix predecessor lists by removing any unreachable predecessors
    for (Block c : blocks) {
      BlockImpl cur = (BlockImpl) c;
      for (Block pred : cur.getPredecessors()) {
        if (!blocks.contains(pred)) {
          cur.removePredecessor((BlockImpl) pred);
        }
      }
    }

    // remove empty blocks
    Set<Block> dontVisit = new HashSet<>();
    for (Block cur : blocks) {
      if (dontVisit.contains(cur)) {
        continue;
      }

      if (cur.getType() == BlockType.REGULAR_BLOCK) {
        RegularBlockImpl b = (RegularBlockImpl) cur;
        if (b.isEmpty()) {
          Set<RegularBlockImpl> emptyBlocks = new HashSet<>();
          Set<PredecessorHolder> predecessors = new LinkedHashSet<>();
          BlockImpl succ = computeNeighborhoodOfEmptyBlock(b, emptyBlocks, predecessors);
          // If the empty blocks lead to a cycle of empty blocks, then `succ` is in the cycle.
          // Retain `succ`, as the only block in the cycle.
          boolean isCycle = emptyBlocks.remove(succ);
          for (RegularBlockImpl e : emptyBlocks) {
            succ.removePredecessor(e);
            dontVisit.add(e);
          }
          for (PredecessorHolder p : predecessors) {
            BlockImpl block = p.getBlock();
            dontVisit.add(block);
            succ.removePredecessor(block);
            p.setSuccessor(succ);
          }
          if (isCycle) {
            ((RegularBlockImpl) succ).setSuccessor(succ);
            dontVisit.add(succ);
          }
          removedBlocks.addAll(emptyBlocks);
        }
      }
    }

    // remove useless conditional blocks
    /* Issue 3267 revealed that this is a dangerous optimization:
       it merges a block that evaluates one condition onto an unrelated following block,
       which can also be a condition. The then/else stores from the first block are still
       set, leading to incorrect results for the then/else stores in the following block.
       The correct result would be to merge the then/else stores from the previous block.
       However, as this is late in the CFG construction, I didn't see how to add e.g. a
       dummy variable declaration node in a dummy regular block, which would cause a merge.
       So for now, let's not perform this optimization.
       It would be interesting to know how large the impact of this optimization is.

    worklist = cfg.getAllBlocks();
    for (Block c : worklist) {
        BlockImpl cur = (BlockImpl) c;

        if (cur.getType() == BlockType.CONDITIONAL_BLOCK) {
            ConditionalBlockImpl cb = (ConditionalBlockImpl) cur;
            assert cb.getPredecessors().size() == 1;
            if (cb.getThenSuccessor() == cb.getElseSuccessor()) {
                BlockImpl pred = cb.getPredecessors().iterator().next();
                PredecessorHolder predecessorHolder = getPredecessorHolder(pred, cb);
                BlockImpl succ = (BlockImpl) cb.getThenSuccessor();
                succ.removePredecessor(cb);
                predecessorHolder.setSuccessor(succ);
            }
        }
    }
    */

    blocks.removeAll(removedBlocks);
    mergeConsecutiveBlocks(blocks);
    return cfg;
  }

  /**
   * Simplifies the CFG by merging consecutive single-successor blocks.
   *
   * @param blocks the set of blocks to process
   */
  @SuppressWarnings({
    "interning:not.interned", // CFG node comparisons
    "nullness" // TODO: successors
  })
  /*package-protected*/ static void mergeConsecutiveBlocks(Set<Block> blocks) {

    // This transformation removes blocks from the CFG.
    // We might process a block AFTER it has been removed and its nodes have been moved
    // somewhere else.  When this happens the correct behavior is to just skip the removed
    // block; to do so, we need to remember which blocks have been removed.
    Set<Block> removedBlocks = new HashSet<>();

    for (Block cur : blocks) {
      // Skip this block if it was already merged into another.
      if (removedBlocks.contains(cur)) {
        continue;
      }

      // There may be many blocks to merge in series.
      //
      // ... \                   /> ...
      // ... --> cur -> b2 -> b3 -> ...
      // ... /                   \> ...
      //
      // This loop merges the successor into `cur` until it can't do so anymore.
      boolean didMerge;
      do {
        didMerge = false;
        if (cur.getType() == BlockType.REGULAR_BLOCK) {
          RegularBlockImpl b = (RegularBlockImpl) cur;
          Block succ = b.getRegularSuccessor();
          if (succ.getType() == BlockType.REGULAR_BLOCK) {
            RegularBlockImpl rs = (RegularBlockImpl) succ;
            if (rs.getRegularSuccessor() == rs) {
              // Do not attempt to merge a block with a self edge (which would
              // infinite-loop if it were run), as it leads to non-termination
              // in the merging algorithm.
              break;
            }
            if (rs.getPredecessors().size() == 1) {
              b.setSuccessor(rs.getRegularSuccessor());
              b.addNodes(rs.getNodes());
              rs.getRegularSuccessor().removePredecessor(rs);
              removedBlocks.add(rs);
              didMerge = true;
            }
          }
        }
      } while (didMerge);
    }
  }

  /**
   * Computes the set of empty regular basic blocks {@code emptyBlocks}, starting at {@code start}
   * and going both forward and backwards. Furthermore, computes the predecessors of these empty
   * blocks ({@code predecessors}), and their single successor (return value).
   *
   * <p>If following successors from {@code start} leads to a cycle of empty blocks, as for {@code
   * for (;;) { continue; }}, then the empty blocks have no successor outside {@code emptyBlocks}.
   * In that case, this method returns a block that is in the cycle and is therefore in {@code
   * emptyBlocks}.
   *
   * @param start the starting point of the search (an empty, regular basic block)
   * @param emptyBlocks a set to be filled by this method with all empty basic blocks found
   *     (including {@code start})
   * @param predecessors a set to be filled by this method with all predecessors
   * @return the single successor of the set of the empty basic blocks, or an element of {@code
   *     emptyBlocks} if the empty basic blocks lead to a cycle of empty basic blocks
   */
  @SuppressWarnings("nullness") // successors
  /*package-protected*/ static BlockImpl computeNeighborhoodOfEmptyBlock(
      RegularBlockImpl start,
      @Growable Set<RegularBlockImpl> emptyBlocks,
      @Growable Set<PredecessorHolder> predecessors) {

    // get empty neighborhood that come before 'start'
    computeNeighborhoodOfEmptyBlockBackwards(start, emptyBlocks, predecessors);

    // go forward
    BlockImpl succ = (BlockImpl) start.getSuccessor();
    while (succ.getType() == BlockType.REGULAR_BLOCK) {
      RegularBlockImpl cur = (RegularBlockImpl) succ;
      // If `cur` is already in `emptyBlocks`, then `cur` is in a cycle of empty blocks:  `cur` is a
      // successor of a block that this method has visited, and `cur` also leads to such a block.
      if (!cur.isEmpty() || emptyBlocks.contains(cur)) {
        break;
      }
      computeNeighborhoodOfEmptyBlockBackwards(cur, emptyBlocks, predecessors);
      succ = (BlockImpl) cur.getSuccessor();
    }
    return succ;
  }

  /**
   * Computes the set of empty regular basic blocks {@code emptyBlocks}, starting at {@code start}
   * and looking only backwards in the control flow graph. Furthermore, computes the predecessors of
   * these empty blocks ({@code predecessors}).
   *
   * @param start the starting point of the search (an empty, regular basic block)
   * @param emptyBlocks a set to be filled by this method with all empty basic blocks found
   *     (including {@code start})
   * @param predecessors a set to be filled by this method with all predecessors
   */
  /*package-protected*/ static void computeNeighborhoodOfEmptyBlockBackwards(
      RegularBlockImpl start,
      @Growable Set<RegularBlockImpl> emptyBlocks,
      @Growable Set<PredecessorHolder> predecessors) {

    RegularBlockImpl cur = start;
    emptyBlocks.add(cur);
    for (Block p : cur.getPredecessors()) {
      BlockImpl pred = (BlockImpl) p;
      switch (pred.getType()) {
        case SPECIAL_BLOCK, CONDITIONAL_BLOCK, EXCEPTION_BLOCK ->
            // add pred correctly to predecessor list
            predecessors.add(getPredecessorHolder(pred, cur));
        case REGULAR_BLOCK -> {
          RegularBlockImpl r = (RegularBlockImpl) pred;
          if (r.isEmpty()) {
            // recursively look backwards
            if (!emptyBlocks.contains(r)) {
              computeNeighborhoodOfEmptyBlockBackwards(r, emptyBlocks, predecessors);
            }
          } else {
            // add pred correctly to predecessor list
            predecessors.add(getPredecessorHolder(pred, cur));
          }
        }
      }
    }
  }

  /**
   * Returns a predecessor holder that can be used to set the successor of {@code pred} in the place
   * where previously the edge pointed to {@code cur}. Additionally, the predecessor holder also
   * takes care of unlinking (i.e., removing the {@code pred} from {@code cur}'s predecessors).
   *
   * @param pred a block whose successor should be set
   * @param cur the previous successor of {@code pred}
   * @return a predecessor holder to set the successor of {@code pred}
   */
  @SuppressWarnings("interning:not.interned") // AST node comparisons
  /*package-protected*/ static PredecessorHolder getPredecessorHolder(
      BlockImpl pred, BlockImpl cur) {
    switch (pred.getType()) {
      case SPECIAL_BLOCK -> {
        SingleSuccessorBlockImpl s = (SingleSuccessorBlockImpl) pred;
        return singleSuccessorHolder(s, cur);
      }
      case CONDITIONAL_BLOCK -> {
        // add pred correctly to predecessor list
        ConditionalBlockImpl c = (ConditionalBlockImpl) pred;
        if (c.getThenSuccessor() == cur) {
          return new PredecessorHolder() {
            @Override
            public void setSuccessor(BlockImpl b) {
              cur.removePredecessor(pred);
              c.setThenSuccessor(b);
            }

            @Override
            public BlockImpl getBlock() {
              return c;
            }
          };
        } else {
          assert c.getElseSuccessor() == cur;
          return new PredecessorHolder() {
            @Override
            public void setSuccessor(BlockImpl b) {
              cur.removePredecessor(pred);
              c.setElseSuccessor(b);
            }

            @Override
            public BlockImpl getBlock() {
              return c;
            }
          };
        }
      }
      case EXCEPTION_BLOCK -> {
        // add pred correctly to predecessor list
        ExceptionBlockImpl e = (ExceptionBlockImpl) pred;
        if (e.getSuccessor() == cur) {
          return singleSuccessorHolder(e, cur);
        } else {
          @SuppressWarnings("keyfor:assignment") // ignore keyfor type
          Set<Map.Entry<TypeMirror, Set<Block>>> entrySet = e.getExceptionalSuccessors().entrySet();
          for (Map.Entry<TypeMirror, Set<Block>> entry : entrySet) {
            if (entry.getValue().contains(cur)) {
              return new PredecessorHolder() {
                @Override
                public void setSuccessor(BlockImpl b) {
                  cur.removePredecessor(pred);
                  e.addExceptionalSuccessor(b, entry.getKey());
                }

                @Override
                public BlockImpl getBlock() {
                  return e;
                }
              };
            }
          }
        }
        throw new BugInCF("Unreachable");
      }
      case REGULAR_BLOCK -> {
        RegularBlockImpl r = (RegularBlockImpl) pred;
        return singleSuccessorHolder(r, cur);
      }
      default -> throw new BugInCF("Unexpected block type " + pred.getType());
    }
  }

  /**
   * Returns a {@link PredecessorHolder} that sets the successor of a single successor block {@code
   * s}.
   *
   * @param s a block whose single successor to set
   * @param old the previous successor, which is being replaced
   * @return a {@link PredecessorHolder} that sets the successor of a single successor block {@code
   *     s}
   */
  /*package-protected*/ static PredecessorHolder singleSuccessorHolder(
      SingleSuccessorBlockImpl s, BlockImpl old) {
    return new PredecessorHolder() {
      @Override
      public void setSuccessor(BlockImpl b) {
        old.removePredecessor(s);
        s.setSuccessor(b);
      }

      @Override
      public BlockImpl getBlock() {
        return s;
      }
    };
  }
}
