package org.checkerframework.dataflow.analysis;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.interning.qual.InternedDistinct;
import org.checkerframework.checker.nullness.qual.EnsuresNonNull;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.RequiresNonNull;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.block.SpecialBlock;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;

/**
 * Implementation of common features for {@link BackwardAnalysisImpl} and {@link
 * ForwardAnalysisImpl}.
 *
 * @param <V> the abstract value type to be tracked by the analysis
 * @param <S> the store type used in the analysis
 * @param <T> the transfer function type that is used to approximate run-time behavior
 */
public abstract class AbstractAnalysis<
        V extends AbstractValue<V>, S extends Store<S>, T extends TransferFunction<V, S>>
    implements Analysis<V, S, T> {

  /** The direction of this analysis. */
  protected final Direction direction;

  /** True if the analysis is currently running. */
  protected boolean isRunning = false;

  /**
   * True if the transfer function is being re-run for a node after the analysis has completed, as
   * by {@code runAnalysisFor}. Such a replay does not change {@link #finalLocalValues}, which is
   * part of the result of the completed analysis.
   */
  protected boolean isReplaying = false;

  /** The transfer function for regular nodes. */
  // TODO: make final. Currently, the transferFunction has a reference to the analysis, so it
  //  can't be created until the Analysis is initialized.
  protected @MonotonicNonNull T transferFunction;

  /** The current control flow graph to perform the analysis on. */
  protected @MonotonicNonNull ControlFlowGraph cfg;

  /**
   * The transfer inputs of every basic block; assumed to be 'no information' if not present. The
   * inputs are before blocks in forward analysis, and are after blocks in backward analysis.
   */
  protected final IdentityHashMap<Block, TransferInput<V, S>> inputs = new IdentityHashMap<>();

  /** The worklist used for the fix-point iteration. */
  protected final Worklist worklist;

  /** Abstract values of nodes. */
  protected final IdentityHashMap<Node, V> nodeValues = new IdentityHashMap<>();

  /** Map from (effectively final) local variable elements to their abstract value. */
  protected final HashMap<VariableElement, V> finalLocalValues = new HashMap<>();

  /**
   * Map from (effectively final) local variable elements to the abstract value that each assignment
   * to the variable most recently produced, or null if that assignment produced no value. A blank
   * final local variable might be assigned by several assignments, as on the two branches of an if
   * statement. {@link #finalLocalValues} maps the variable to the least upper bound of these
   * values, or does not contain the variable if any of the values is null.
   */
  protected final HashMap<VariableElement, IdentityHashMap<AssignmentNode, @Nullable V>>
      finalLocalAssignmentValues = new HashMap<>();

  /**
   * The node that is currently handled in the analysis (if it is running). The following invariant
   * holds:
   *
   * <pre>
   *   !isRunning &rArr; (currentNode == null)
   * </pre>
   */
  // currentNode == null when isRunning is true.
  // See https://github.com/typetools/checker-framework/issues/4115
  protected @InternedDistinct @Nullable Node currentNode;

  /**
   * The tree that is currently being looked at. The transfer function can set this tree to make
   * sure that calls to {@code getValue} will not return information for this given tree.
   */
  protected @InternedDistinct @Nullable Tree currentTree;

  /** The current transfer input when the analysis is running. */
  protected @Nullable TransferInput<V, S> currentInput;

  /**
   * Returns the tree that is currently being looked at. The transfer function can set this tree to
   * make sure that calls to {@code getValue} will not return information for this given tree.
   *
   * @return the tree that is currently being looked at
   */
  public @Nullable Tree getCurrentTree() {
    return currentTree;
  }

  /**
   * Sets the tree that is currently being looked at.
   *
   * @param currentTree the tree that should be currently looked at
   */
  public void setCurrentTree(@FindDistinct Tree currentTree) {
    this.currentTree = currentTree;
  }

  /**
   * Sets the node that is currently being looked at.
   *
   * @param currentNode the node that should be currently looked at
   */
  protected void setCurrentNode(@FindDistinct @Nullable Node currentNode) {
    this.currentNode = currentNode;
  }

  /**
   * Implementation of common features for {@link BackwardAnalysisImpl} and {@link
   * ForwardAnalysisImpl}.
   *
   * @param direction direction of the analysis
   */
  protected AbstractAnalysis(Direction direction) {
    this.direction = direction;
    this.worklist = new Worklist(this.direction);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This is the fixpoint driver for both forward and backward analyses. Subclasses customize the
   * analysis by overriding {@link #initFields}, {@link #initInitialInputs}, and {@link
   * #performAnalysisBlock}, rather than by overriding this method.
   */
  @Override
  public void performAnalysis(ControlFlowGraph cfg) {
    if (isRunning) {
      throw new BugInCF(
          "AbstractAnalysis::performAnalysis() shouldn't be called when the analysis is running.");
    }
    isRunning = true;
    try {
      init(cfg);
      while (!worklist.isEmpty()) {
        Block block = worklist.remove();
        performAnalysisBlock(block);
      }
      assert isRunning;
    } finally {
      // In case init or performAnalysisBlock crashed, reset the state of a running analysis.
      // currentInput is not reset:  runAnalysisFor, which may run after the analysis, returns it
      // for reentrant queries.
      isRunning = false;
      currentNode = null;
      currentTree = null;
    }
  }

  /** Initializes the transfer inputs of every basic block before performing the analysis. */
  @RequiresNonNull("cfg")
  protected abstract void initInitialInputs();

  /**
   * Propagates the stores in {@code currentInput} to the next block in the direction of analysis,
   * according to the {@code flowRule}.
   *
   * @param nextBlock the target block to propagate the stores to
   * @param node the node of the target block
   * @param currentInput the current transfer input
   * @param flowRule the flow rule being used
   * @param addToWorklistAgain true if the block should be added to {@link #worklist} again
   */
  protected abstract void propagateStoresTo(
      Block nextBlock,
      Node node,
      TransferInput<V, S> currentInput,
      Store.FlowRule flowRule,
      boolean addToWorklistAgain);

  @Override
  public boolean isRunning() {
    return isRunning;
  }

  @Override
  public Direction getDirection() {
    return this.direction;
  }

  /** A cache for {@link #getResult()}. */
  private @Nullable AnalysisResult<V, S> getResultCache;

  @Override
  @SuppressWarnings("nullness:contracts.precondition.override") // implementation field
  @RequiresNonNull("cfg")
  public AnalysisResult<V, S> getResult() {
    if (isRunning) {
      throw new BugInCF(
          "AbstractAnalysis::getResult() shouldn't be called when the analysis is running.");
    }
    if (getResultCache == null) {
      getResultCache =
          new AnalysisResult<>(
              nodeValues,
              inputs,
              cfg.getTreeLookup(),
              cfg.getPostfixNodeLookup(),
              finalLocalValues);
    }
    return getResultCache;
  }

  @Override
  public @Nullable T getTransferFunction() {
    return transferFunction;
  }

  @Override
  public @Nullable V getValue(Node n) {
    if (isRunning) {
      // we don't have a org.checkerframework.dataflow fact about the current node yet
      if (currentNode == null
          || currentNode == n
          || (currentTree != null && currentTree == n.getTree())) {
        return null;
      }
      assert !n.isLValue() : "Did not expect an lvalue, but got " + n;
      // fall through when the current node is not 'n'.
    }
    return nodeValues.get(n);
  }

  /**
   * Computes and returns a merged store valid immediately before the nodes corresponding to a given
   * {@link Tree}. If multiple nodes correspond to the tree, this method aggregates their pre-stores
   * using {@link Store#leastUpperBound}. Only intended for use while the analysis is running.
   *
   * @param tree a tree
   * @param analysisCaches caches of analysis results. If it is not null, this method uses and
   *     updates it. It is a map from a TransferInput for a Block to an inner map. The inner map is
   *     from a node within the block to a TransferResult.
   * @return the store immediately before a given {@link Tree}, or null if the tree does not
   *     correspond to any nodes
   */
  public @Nullable S getStoreBefore(
      Tree tree,
      @Nullable Map<TransferInput<V, S>, IdentityHashMap<Node, TransferResult<V, S>>>
          analysisCaches) {
    if (!isRunning()) {
      throw new BugInCF(
          "AbstractAnalysis::getStoreBefore() should only be called when the analysis is running.");
    }
    Set<Node> nodes = getNodesForTree(tree);
    if (nodes == null) {
      return null;
    }
    S merge = null;
    for (Node aNode : nodes) {
      S s = getStoreBefore(aNode, analysisCaches);
      if (merge == null) {
        merge = s;
      } else if (s != null) {
        merge = merge.leastUpperBound(s);
      }
    }
    return merge;
  }

  /**
   * Returns the store immediately before a given {@link Node}. Only intended for use while the
   * analysis is running.
   *
   * @param node a node whose pre-store to return
   * @param analysisCaches caches of analysis results. If it is not null, this method uses and
   *     updates it. It is a map from a TransferInput for a Block to an inner map. The inner map is
   *     from a node within the block to a TransferResult.
   * @return the store immediately before {@code node}, or null if the node is not in a block
   */
  public @Nullable S getStoreBefore(
      Node node,
      @Nullable Map<TransferInput<V, S>, IdentityHashMap<Node, TransferResult<V, S>>>
          analysisCaches) {
    if (!isRunning()) {
      throw new BugInCF(
          "AbstractAnalysis::getStoreBefore() should only be called when the analysis is running.");
    }
    Block block = node.getBlock();
    if (block == null) {
      return null;
    }
    TransferInput<V, S> transferInput = getInput(block);
    if (transferInput == null) {
      return null;
    }
    return runAnalysisFor(
        node, Analysis.BeforeOrAfter.BEFORE, transferInput, getNodeValues(), analysisCaches);
  }

  /**
   * Computes and returns a merged store valid immediately after the nodes corresponding to a given
   * {@link Tree}. If multiple nodes correspond to the tree, this method aggregates their
   * post-stores using {@link Store#leastUpperBound}. Only intended for use while the analysis is
   * running.
   *
   * @param tree a tree
   * @param analysisCaches caches of analysis results. If it is not null, this method uses and
   *     updates it. It is a map from a TransferInput for a Block to a map. The inner map is from a
   *     node within the block to a TransferResult.
   * @return the store immediately after a given tree, or null if the tree does not correspond to
   *     any nodes
   */
  public @Nullable S getStoreAfter(
      Tree tree,
      @Nullable Map<TransferInput<V, S>, IdentityHashMap<Node, TransferResult<V, S>>>
          analysisCaches) {
    if (!isRunning()) {
      throw new BugInCF(
          "AbstractAnalysis::getStoreAfter() should only be called when the analysis is running.");
    }
    Set<Node> nodes = getNodesForTree(tree);
    if (nodes == null) {
      return null;
    }
    S merge = null;
    for (Node node : nodes) {
      S s = getStoreAfter(node, analysisCaches);
      if (merge == null) {
        merge = s;
      } else if (s != null) {
        merge = merge.leastUpperBound(s);
      }
    }
    return merge;
  }

  /**
   * Returns the store immediately after a given {@link Node}. Only intended for use while the
   * analysis is running.
   *
   * @param node node after which the store is returned
   * @param analysisCaches caches of analysis results. If it is not null, this method uses and
   *     updates it. It is a map from a TransferInput for a Block to a map. The inner map is from a
   *     node within the block to a TransferResult.
   * @return the store immediately after a given {@link Node}, or null if the node is not in a block
   */
  public @Nullable S getStoreAfter(
      Node node,
      @Nullable Map<TransferInput<V, S>, IdentityHashMap<Node, TransferResult<V, S>>>
          analysisCaches) {
    if (!isRunning()) {
      throw new BugInCF(
          "AbstractAnalysis::getStoreAfter() should only be called when the analysis is running.");
    }
    Block block = node.getBlock();
    if (block == null) {
      return null;
    }
    TransferInput<V, S> transferInput = getInput(block);
    if (transferInput == null) {
      return null;
    }
    return runAnalysisFor(
        node, Analysis.BeforeOrAfter.AFTER, transferInput, getNodeValues(), analysisCaches);
  }

  /**
   * Returns all current node values.
   *
   * @return {@link #nodeValues}
   */
  public IdentityHashMap<Node, V> getNodeValues() {
    return nodeValues;
  }

  /**
   * Sets all current node values to the given map.
   *
   * @param in the current node values
   */
  @SuppressWarnings("interning:not.interned") // see comment about if-check below
  /*package-private*/ void setNodeValues(IdentityHashMap<Node, V> in) {
    assert !isRunning;
    // The if-check below is not just an optimization.  Without it, this method misbehaves
    // when `in` and `nodeValues` alias: the call to `clear()` clears BOTH objects.  There
    // are some places where `this.nodeValues` flows to the `in` argument (through several
    // other layers of abstraction).
    if (nodeValues != in) {
      nodeValues.clear();
      nodeValues.putAll(in);
    }
  }

  @Override
  @SuppressWarnings("nullness:contracts.precondition.override") // implementation field
  @RequiresNonNull("cfg")
  public @Nullable S getRegularExitStore() {
    SpecialBlock regularExitBlock = cfg.getRegularExitBlock();
    if (inputs.containsKey(regularExitBlock)) {
      return inputs.get(regularExitBlock).getRegularStore();
    } else {
      return null;
    }
  }

  @Override
  @SuppressWarnings("nullness:contracts.precondition.override") // implementation field
  @RequiresNonNull("cfg")
  public @Nullable S getExceptionalExitStore() {
    SpecialBlock exceptionalExitBlock = cfg.getExceptionalExitBlock();
    if (inputs.containsKey(exceptionalExitBlock)) {
      S exceptionalExitStore = inputs.get(exceptionalExitBlock).getRegularStore();
      return exceptionalExitStore;
    } else {
      return null;
    }
  }

  /**
   * Returns the set of {@link Node}s for a given {@link Tree}. Returns null for trees that don't
   * produce a value.
   *
   * @param t the given tree
   * @return the set of nodes corresponding to the given tree
   */
  public @Nullable Set<Node> getNodesForTree(Tree t) {
    if (cfg == null) {
      return null;
    }
    return cfg.getNodesCorrespondingToTree(t);
  }

  /**
   * Returns the set of {@link Node}s for a given {@link Tree}, including the nodes before any
   * implicit conversion of the tree's value. For example, if the value of a method invocation is
   * widened from {@code int} to {@code long}, the result contains the {@code MethodInvocationNode},
   * whereas {@link #getNodesForTree} returns only the {@code WideningConversionNode}. The result
   * may also contain conversion nodes, such as that {@code WideningConversionNode}, so a client
   * should select the nodes of the kind that it needs. Returns null for trees that don't produce a
   * value.
   *
   * @param t the given tree
   * @return the set of nodes corresponding to the given tree, including those before implicit
   *     conversion
   */
  public @Nullable Set<Node> getUnconvertedNodesForTree(Tree t) {
    if (cfg == null) {
      return null;
    }
    return cfg.getTreeLookup().get(t);
  }

  @Override
  public @Nullable V getValue(Tree t) {
    // Dataflow is analyzing the tree, so no value is available.
    if (t == currentTree || cfg == null) {
      return null;
    }
    V result = getValue(getNodesForTree(t));
    if (result == null) {
      result = getValue(cfg.getTreeLookup().get(t));
    }
    return result;
  }

  /**
   * Returns the least upper bound of the values of {@code nodes}.
   *
   * @param nodes a set of nodes
   * @return the least upper bound of the values of {@code nodes}
   */
  private @Nullable V getValue(@Nullable Set<Node> nodes) {
    if (nodes == null) {
      return null;
    }

    V merged = null;
    for (Node aNode : nodes) {
      if (aNode.isLValue()) {
        return null;
      }
      V v = getValue(aNode);
      if (merged == null) {
        merged = v;
      } else if (v != null) {
        merged = merged.leastUpperBound(v);
      }
    }

    return merged;
  }

  /**
   * Returns the {@link MethodTree} of the current CFG if the argument {@link Tree} maps to a {@link
   * Node} in the CFG or {@code null} otherwise.
   *
   * @param t the given tree
   * @return the method tree that contains the given tree
   */
  public @Nullable MethodTree getEnclosingMethod(Tree t) {
    if (cfg == null) {
      return null;
    }
    return cfg.getEnclosingMethod(t);
  }

  /**
   * Returns the {@link ClassTree} of the current CFG if the argument {@link Tree} maps to a {@link
   * Node} in the CFG or {@code null} otherwise.
   *
   * @param t the given tree
   * @return the class tree that contains the given tree
   */
  public @Nullable ClassTree getEnclosingClass(Tree t) {
    if (cfg == null) {
      return null;
    }
    return cfg.getEnclosingClass(t);
  }

  /**
   * Calls the transfer function for node {@code node}, after setting that node as the current node.
   * This method requires a {@code transferInput} that the method can modify.
   *
   * @param node the given node
   * @param transferInput the transfer input
   * @return the output of the transfer function
   */
  protected TransferResult<V, S> callTransferFunction(
      Node node, TransferInput<V, S> transferInput) {
    assert transferFunction != null : "@AssumeAssertion(nullness): invariant";
    if (node.isLValue()) {
      // TODO: should the default behavior return a regular transfer result, a conditional
      // transfer result (depending on store.containsTwoStores()), or is the following
      // correct?
      return new RegularTransferResult<>(null, transferInput.getRegularStore());
    }
    transferInput.node = node;
    setCurrentNode(node);
    TransferResult<V, S> transferResult = node.accept(transferFunction, transferInput);
    setCurrentNode(null);
    // A replay sees only the re-run assignment, so it must not change the completed result.
    if (!isReplaying && node instanceof AssignmentNode assignment) {
      // store the flow-refined value effectively for final local variables
      Node lhst = assignment.getTarget();
      if (lhst instanceof LocalVariableNode lhs) {
        VariableElement elem = lhs.getElement();
        if (ElementUtils.isEffectivelyFinal(elem)) {
          // A blank final local variable might be assigned on several paths, so join the values
          // of all its assignments.  An assignment's value replaces the value that an earlier
          // visit of the same assignment produced.
          IdentityHashMap<AssignmentNode, @Nullable V> assignmentValues =
              finalLocalAssignmentValues.computeIfAbsent(elem, e -> new IdentityHashMap<>());
          assignmentValues.put(assignment, transferResult.getResultValue());
          @Nullable V joined = null;
          for (@Nullable V value : assignmentValues.values()) {
            if (value == null) {
              joined = null;
              break;
            }
            joined = joined == null ? value : joined.leastUpperBound(value);
          }
          if (joined != null) {
            finalLocalValues.put(elem, joined);
          } else {
            finalLocalValues.remove(elem);
          }
        }
      }
    }
    return transferResult;
  }

  /**
   * Initializes the analysis with a new control flow graph.
   *
   * @param cfg the control flow graph to use
   */
  protected final void init(ControlFlowGraph cfg) {
    initFields(cfg);
    initInitialInputs();
  }

  /**
   * Returns true if exceptional control flow for a particular exception type should be ignored.
   *
   * <p>The default implementation always returns {@code false}. Subclasses should override the
   * method to implement a different policy.
   *
   * @param exceptionType the exception type
   * @return {@code true} if exceptional control flow due to {@code exceptionType} should be
   *     ignored, {@code false} otherwise
   */
  protected boolean isIgnoredExceptionType(TypeMirror exceptionType) {
    return false;
  }

  /**
   * Returns true if the analysis should not propagate a store along the exceptional edges of {@code
   * node} that are labeled {@code exceptionType}.
   *
   * <p>The default implementation returns the result of {@link #isIgnoredExceptionType} for {@code
   * exceptionType}. Subclasses can override the method to ignore an edge because of the node that
   * it leaves, such as an {@link org.checkerframework.dataflow.cfg.node.AddSuppressedMarkerNode}.
   *
   * @param node a node that might throw an exception
   * @param exceptionType the label of an exceptional edge of {@code node}
   * @return true if the analysis should not propagate a store along the exceptional edges of {@code
   *     node} that are labeled {@code exceptionType}
   */
  protected boolean isIgnoredExceptionalEdge(Node node, TypeMirror exceptionType) {
    return isIgnoredExceptionType(exceptionType);
  }

  /**
   * Initializes fields of this object based on a given control flow graph. Subclasses can override
   * this method to initialize customized fields.
   *
   * @param cfg a given control flow graph
   */
  @EnsuresNonNull("this.cfg")
  protected void initFields(ControlFlowGraph cfg) {
    inputs.clear();
    nodeValues.clear();
    finalLocalValues.clear();
    finalLocalAssignmentValues.clear();
    this.cfg = cfg;
    getResultCache = null;
  }

  /**
   * Updates the value of node {@code node} in {@link #nodeValues} to the value of the {@code
   * transferResult}. Returns true if the node's value changed, or a store was updated.
   *
   * <p>If the transfer result has no value, this removes the node's value from an earlier visit, if
   * any. Otherwise a later read of the node's value, such as by the node's parent, would see a
   * value that the current visit did not produce.
   *
   * @param node the node to update
   * @param transferResult the transfer result being updated
   * @return true if the node's value changed, or a store was updated
   */
  protected boolean updateNodeValues(Node node, TransferResult<V, S> transferResult) {
    @Nullable V newVal = transferResult.getResultValue();
    @Nullable V oldVal = newVal == null ? nodeValues.remove(node) : nodeValues.put(node, newVal);
    boolean nodeValueChanged = !Objects.equals(oldVal, newVal);
    return nodeValueChanged || transferResult.storeChanged();
  }

  /**
   * Adds a basic block to {@link #worklist}. If {@code b} is already present, the method does
   * nothing.
   *
   * @param b the block to add to {@link #worklist}
   */
  protected void addToWorklist(Block b) {
    // TODO: This costs linear (!) time.  Use a more efficient way to check if b is already
    // present.
    // Two possibilities:
    //  * add unconditionally, and detect duplicates when removing from the queue.
    //  * maintain a HashSet of the elements that are already in the queue.
    if (!worklist.contains(b)) {
      worklist.add(b);
    }
  }

  /**
   * A worklist is a priority queue of blocks in which the order is given by depth-first ordering to
   * place non-loop predecessors ahead of successors.
   */
  protected static class Worklist {

    /** Map all blocks in the CFG to their depth-first order. */
    protected final IdentityHashMap<Block, Integer> depthFirstOrder = new IdentityHashMap<>();

    /**
     * A comparator to allow the priority queue to order blocks by their depth-first order, used by
     * forward analysis.
     */
    public class ForwardDfoComparator implements Comparator<Block> {
      /** Creates a new ForwardDfoComparator. */
      public ForwardDfoComparator() {}

      @SuppressWarnings("nullness:unboxing.of.nullable")
      @Override
      public int compare(Block b1, Block b2) {
        return depthFirstOrder.get(b1) - depthFirstOrder.get(b2);
      }
    }

    /**
     * A comparator to allow the priority queue to order blocks by their depth-first order, used by
     * backward analysis.
     */
    public class BackwardDfoComparator implements Comparator<Block> {
      /** Creates a new BackwardDfoComparator. */
      public BackwardDfoComparator() {}

      @SuppressWarnings("nullness:unboxing.of.nullable")
      @Override
      public int compare(Block b1, Block b2) {
        return depthFirstOrder.get(b2) - depthFirstOrder.get(b1);
      }
    }

    /** The backing priority queue. */
    protected final PriorityQueue<Block> queue;

    /** Contains the same elements as {@link #queue}, for faster lookup. */
    protected final Set<Block> queueSet;

    /**
     * Creates a Worklist.
     *
     * @param direction the direction (forward or backward)
     */
    public Worklist(Direction direction) {
      if (direction == Direction.FORWARD) {
        queue = new PriorityQueue<>(new ForwardDfoComparator());
        queueSet = new HashSet<>();
      } else if (direction == Direction.BACKWARD) {
        queue = new PriorityQueue<>(new BackwardDfoComparator());
        queueSet = new HashSet<>();
      } else {
        throw new BugInCF("Unexpected Direction: " + direction.name());
      }
    }

    /**
     * Processes the control flow graph.
     *
     * <p>This implementation sets the depth-first order for each block, by adding the blocks to
     * {@link #depthFirstOrder}.
     *
     * @param cfg the control flow graph to process
     */
    public void process(ControlFlowGraph cfg) {
      depthFirstOrder.clear();
      int count = 1;
      for (Block b : cfg.getDepthFirstOrderedBlocks()) {
        depthFirstOrder.put(b, count++);
      }

      queue.clear();
      queueSet.clear();
    }

    /**
     * See {@link PriorityQueue#isEmpty}.
     *
     * @see PriorityQueue#isEmpty
     * @return true if this Worklist is empty
     */
    @Pure
    public boolean isEmpty() {
      assert queue.isEmpty() == queueSet.isEmpty();
      return queue.isEmpty();
    }

    /**
     * Returns true if this Worklist contains the given block.
     *
     * @param block the given block to check
     * @return true if this Worklist contains the given block
     */
    public boolean contains(Block block) {
      return queueSet.contains(block);
    }

    /**
     * Adds the given block to this Worklist. Adds unconditionally: does not check containment
     * first.
     *
     * @param block the block to add to this Worklist
     */
    public void add(Block block) {
      queue.add(block);
      queueSet.add(block);
    }

    /**
     * Removes and returns the head of this Worklist, or null if this Worklist is empty.
     *
     * @see PriorityQueue#poll
     * @return the head of this Worklist, or null if this Worklist is empty
     */
    public @Nullable Block poll() {
      Block result = queue.poll();
      if (result != null) {
        queueSet.remove(result);
      }
      return result;
    }

    /**
     * Removes and returns the head of this Worklist.
     *
     * @see PriorityQueue#remove
     * @return the head of this Worklist
     */
    public Block remove() {
      Block result = queue.remove();
      queueSet.remove(result);
      return result;
    }

    @Override
    public String toString() {
      return "Worklist(" + queue + ")";
    }
  }
}
