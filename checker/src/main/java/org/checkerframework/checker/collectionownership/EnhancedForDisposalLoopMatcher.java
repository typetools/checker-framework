package org.checkerframework.checker.collectionownership;

import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.block.ConditionalBlock;
import org.checkerframework.dataflow.cfg.block.SingleSuccessorBlock;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.javacutil.BugInCF;
import org.plumelib.util.IPair;

/** Matches enhanced-`for` {@link DisposalLoopInfo} from CFG. */
final class EnhancedForDisposalLoopMatcher {

  /** The CO type factory used for collection-ownership queries. */
  private final CollectionOwnershipAnnotatedTypeFactory coAtf;

  /** The CFG of the method currently being scanned. */
  private final ControlFlowGraph cfg;

  /**
   * A map from each enhanced-for-loop of {@link #cfg} to the iterator {@code next()} nodes of its
   * CFG copies, or null before {@link #getNextNodesByLoop} first computes it.
   */
  private @Nullable Map<EnhancedForLoopTree, List<MethodInvocationNode>> nextNodesByLoop = null;

  /**
   * Creates a matcher for enhanced-`for` disposal loops.
   *
   * @param coAtf the CO type factory
   * @param cfg the CFG being scanned
   */
  EnhancedForDisposalLoopMatcher(
      CollectionOwnershipAnnotatedTypeFactory coAtf, ControlFlowGraph cfg) {
    this.coAtf = coAtf;
    this.cfg = cfg;
  }

  /**
   * Returns a {@link DisposalLoopInfo} for each CFG copy of the enhanced-for-loop, if the loop
   * iterates over a resource collection and {@link DisposalLoopBodyScanner} accepts its body.
   *
   * <p>A loop can have several CFG copies, because the CFG copies a {@code finally} block for each
   * way of leaving its {@code try} block. For example, the CFG has one copy of this loop that the
   * {@code return} reaches, and another that normal completion of the {@code try} block reaches:
   *
   * <pre>{@code
   * try {
   *   if (b) {
   *     return;
   *   }
   * } finally {
   *   for (Resource r : list) {
   *     r.close();
   *   }
   * }
   * }</pre>
   *
   * @param tree the enhanced-for-loop to inspect
   * @return a disposal loop info for each CFG copy of the loop, or an empty set if the loop does
   *     not match
   */
  Set<DisposalLoopInfo> match(EnhancedForLoopTree tree) {
    if (!coAtf.isResourceCollection(tree.getExpression())) {
      return Set.of();
    }
    if (!new DisposalLoopBodyScanner(tree.getExpression(), coAtf, cfg)
        .accepts(tree.getStatement())) {
      return Set.of();
    }
    return resolveEnhancedForLoop(tree);
  }

  /**
   * Resolves every CFG copy of {@code tree} to a {@link DisposalLoopInfo}. See {@link #match}.
   *
   * @param tree the enhanced-for-loop to resolve
   * @return the CFG-resolved loop infos, one per CFG copy that can be resolved
   */
  private Set<DisposalLoopInfo> resolveEnhancedForLoop(EnhancedForLoopTree tree) {
    Set<DisposalLoopInfo> resolvedLoops = new LinkedHashSet<>();
    for (MethodInvocationNode nextNode :
        getNextNodesByLoop().getOrDefault(tree, Collections.emptyList())) {
      DisposalLoopInfo resolvedLoop = resolveEnhancedForLoop(nextNode, tree);
      if (resolvedLoop != null) {
        resolvedLoops.add(resolvedLoop);
      }
    }
    return resolvedLoops;
  }

  /**
   * Returns a map from each enhanced-for-loop of the CFG to the desugared iterator {@code next()}
   * nodes of the loop's CFG copies, in the order of a breadth-first traversal of the CFG. (Only the
   * {@code next()} node is tagged with its loop; the {@code hasNext()} node is not.) This method
   * traverses the CFG only on its first call, so that a method with many loops does not traverse
   * its CFG once per loop.
   *
   * @return a map from each enhanced-for-loop to the {@code next()} nodes of its CFG copies
   */
  private Map<EnhancedForLoopTree, List<MethodInvocationNode>> getNextNodesByLoop() {
    Map<EnhancedForLoopTree, List<MethodInvocationNode>> result = nextNodesByLoop;
    if (result != null) {
      return result;
    }
    result = new HashMap<>();
    Block entryBlock = cfg.getEntryBlock();
    Set<Block> visitedBlocks = new HashSet<>();
    Deque<Block> worklist = new ArrayDeque<>();
    worklist.add(entryBlock);
    visitedBlocks.add(entryBlock);

    while (!worklist.isEmpty()) {
      Block currentBlock = worklist.removeFirst();
      for (Node node : currentBlock.getNodes()) {
        if (node instanceof MethodInvocationNode methodInvocationNode
            && methodInvocationNode.getIterableExpression() != null) {
          EnhancedForLoopTree loop = methodInvocationNode.getEnhancedForLoop();
          if (loop != null) {
            result.computeIfAbsent(loop, k -> new ArrayList<>()).add(methodInvocationNode);
          }
        }
      }

      // Ignored exceptional successors are not traversed: dataflow does not analyze a copy that
      // is reachable only through them, and the consistency analysis never reaches it.
      for (IPair<Block, @Nullable TypeMirror> successorAndExceptionType :
          CollectionOwnershipUtils.getSuccessorsExceptIgnoredExceptions(currentBlock, coAtf)) {
        Block successorBlock = successorAndExceptionType.first;
        if (successorBlock != null && visitedBlocks.add(successorBlock)) {
          worklist.addLast(successorBlock);
        }
      }
    }

    nextNodesByLoop = result;
    return result;
  }

  /**
   * Returns the resolved disposal loop info for the target enhanced-for-loop {@code tree} over a
   * resource collection.
   *
   * <p>Starting from the desugared iterator {@code next()} node (the only node whose {@link
   * MethodInvocationNode#getEnhancedForLoop()} is set), this walks forward to recover the
   * loop-variable assignment and body-entry block, then walks backward to recover the {@code
   * hasNext()} loop condition and the update block.
   *
   * @param methodInvocationNode the iterator {@code next()} invocation of {@code tree}
   * @param tree the enhanced-for-loop being resolved
   * @return the resolved loop info, or {@code null} if it cannot be resolved
   */
  private @Nullable DisposalLoopInfo resolveEnhancedForLoop(
      MethodInvocationNode methodInvocationNode, @FindDistinct EnhancedForLoopTree tree) {
    VariableTree loopVariable = tree.getVariable();

    // Walk forward from the iterator `next()` node to find the assignment that initializes the
    // loop variable from `next()`. The loop body starts right after that assignment, in the same
    // block.
    Block blockContainingNext = methodInvocationNode.getBlock();
    if (!(blockContainingNext instanceof SingleSuccessorBlock singleSuccessorBlock)) {
      return null;
    }
    Iterator<Node> nodeIterator = singleSuccessorBlock.getNodes().iterator();
    Node loopVariableNode = null;
    Node candidateNode;
    boolean isAssignmentOfLoopVariable;
    do {
      while (!nodeIterator.hasNext()) {
        Block successor = singleSuccessorBlock.getSuccessor();
        if (!(successor instanceof SingleSuccessorBlock nextBlock)) {
          return null;
        }
        singleSuccessorBlock = nextBlock;
        nodeIterator = singleSuccessorBlock.getNodes().iterator();
      }
      candidateNode = nodeIterator.next();
      isAssignmentOfLoopVariable = false;
      if ((candidateNode instanceof AssignmentNode)
          && (candidateNode.getTree() instanceof VariableTree iteratorVariableDeclaration)) {
        loopVariableNode = ((AssignmentNode) candidateNode).getTarget();
        isAssignmentOfLoopVariable =
            iteratorVariableDeclaration.getName() == loopVariable.getName();
      }
    } while (!isAssignmentOfLoopVariable);
    Block loopBodyEntryBlock = singleSuccessorBlock;

    // Walk backward from the iterator `next()` node to recover the `hasNext()` loop-condition node
    // for this desugared enhanced-for.
    Block currentBlock = blockContainingNext;
    nodeIterator = currentBlock.getNodes().iterator();
    Node loopConditionNode;
    boolean isLoopCondition;
    do {
      while (!nodeIterator.hasNext()) {
        Set<Block> predecessorBlocks = currentBlock.getPredecessors();
        if (predecessorBlocks.size() == 1) {
          currentBlock = predecessorBlocks.iterator().next();
          nodeIterator = currentBlock.getNodes().iterator();
        } else {
          return null;
        }
      }
      loopConditionNode = nodeIterator.next();
      isLoopCondition = false;
      if (loopConditionNode instanceof MethodInvocationNode) {
        MethodInvocationTree methodInvocationTree =
            ((MethodInvocationNode) loopConditionNode).getTree();
        isLoopCondition =
            methodInvocationTree != null && coAtf.isIteratorHasNextCall(methodInvocationTree);
      }
    } while (!isLoopCondition);

    Block blockContainingLoopCondition = loopConditionNode.getBlock();
    if (blockContainingLoopCondition == null) {
      return null;
    }
    // The `hasNext()` call is in an exception block, whose regular successor is the conditional
    // block and whose other successors are exceptional.
    if (!(blockContainingLoopCondition instanceof SingleSuccessorBlock loopConditionSsb)) {
      throw new BugInCF(
          "loop condition block is not a SingleSuccessorBlock, but: "
              + blockContainingLoopCondition.getClass());
    }
    Block maybeConditionalBlock = loopConditionSsb.getSuccessor();
    if (!(maybeConditionalBlock instanceof ConditionalBlock conditionalBlock)) {
      throw new BugInCF(
          "loop condition successor is not ConditionalBlock, but: "
              + (maybeConditionalBlock == null ? null : maybeConditionalBlock.getClass()));
    }
    // The loop-update (back-edge) block is the block that starts evaluating the loop condition:
    // the block that contains the receiver of `hasNext()`.  The `hasNext()` call itself is in a
    // later block, because the call can throw an exception.
    Block loopUpdateBlock =
        ((MethodInvocationNode) loopConditionNode).getTarget().getReceiver().getBlock();
    if (loopVariableNode == null || loopUpdateBlock == null) {
      return null;
    }
    Tree loopVariableTree = loopVariableNode.getTree();
    Tree loopConditionTree = loopConditionNode.getTree();
    if (loopVariableTree == null || loopConditionTree == null) {
      return null;
    }

    return new DisposalLoopInfo(
        tree.getExpression(),
        loopVariableTree,
        loopVariableNode,
        loopConditionTree,
        conditionalBlock,
        loopBodyEntryBlock,
        loopUpdateBlock);
  }
}
