package org.checkerframework.checker.collectionownership;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.block.ConditionalBlock;
import org.checkerframework.dataflow.cfg.block.SingleSuccessorBlock;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.javacutil.TreeUtils;

/** Matches indexed `for` {@link DisposalLoopInfo}s that iterate over a resource collection. */
final class IndexedForDisposalLoopMatcher {

  /** The CO type factory used for collection-ownership queries. */
  private final CollectionOwnershipAnnotatedTypeFactory coAtf;

  /** The CFG of the method currently being scanned. */
  private final ControlFlowGraph cfg;

  /**
   * Creates a matcher for indexed `for` disposal loops.
   *
   * @param coAtf the CO type factory
   * @param cfg the CFG being scanned
   */
  IndexedForDisposalLoopMatcher(
      CollectionOwnershipAnnotatedTypeFactory coAtf, ControlFlowGraph cfg) {
    this.coAtf = coAtf;
    this.cfg = cfg;
  }

  /**
   * Returns the {@link DisposalLoopInfo} if the {@code for} loop {@code tree} iterates over a
   * resource collection satisfying the following rules:
   *
   * <ul>
   *   <li>exactly one loop initializer statement and one update expression
   *   <li>initialization must be of the form {@code int i = 0}, and {@code i} must have type {@code
   *       int}
   *   <li>condition must be of the form {@code i < collection.size()}, where {@code collection} is
   *       a variable or field
   *   <li>update must be prefix or postfix {@code ++}
   *   <li>no overwrite in the loop body of the index variable
   *   <li>{@link DisposalLoopBodyScanner} accepts the loop body
   *   <li>at least one access of the iterated collection element consistent with the loop header
   *       (e.g., {@code collection.get(i)}) in the loop body
   * </ul>
   *
   * <p>For example:
   *
   * <pre>{@code
   * for (int i = 0; i < collection.size(); i++) {
   *   Resource resource = collection.get(i);
   *   resource.close();
   * }
   * }</pre>
   *
   * <p>A loop can have several CFG copies, because the CFG copies a {@code finally} block for each
   * way of leaving its {@code try} block; see {@link EnhancedForDisposalLoopMatcher#match}.
   *
   * @param tree the `for` loop to inspect
   * @return a disposal loop info for each CFG copy of the loop, or an empty set if the loop does
   *     not match
   */
  Set<DisposalLoopInfo> match(ForLoopTree tree) {
    // Reject the loop if it doesn't have exactly one initializer and one update.
    if (tree.getInitializer().size() != 1 || tree.getUpdate().size() != 1) {
      return Set.of();
    }

    StatementTree initializer = tree.getInitializer().get(0);
    ExpressionStatementTree update = tree.getUpdate().get(0);
    ExpressionTree rawCondition = tree.getCondition();
    if (rawCondition == null) {
      return Set.of();
    }
    ExpressionTree condition = TreeUtils.withoutParens(rawCondition);
    if (!(condition instanceof BinaryTree binaryTreeCondition)) {
      return Set.of();
    }

    VariableElement indexVariable = indexVariableIfCanonicalIndexLoop(initializer, update);
    if (indexVariable == null) {
      return Set.of();
    }

    ExpressionTree collectionExpression =
        resourceCollectionIfConditionMatches(binaryTreeCondition, indexVariable);
    if (collectionExpression == null) {
      return Set.of();
    }
    // The loop evaluates the collection expression on every iteration, so it must be a variable or
    // field: a method might return a different collection each time.
    ExpressionTree collectionWithoutParens = TreeUtils.withoutParens(collectionExpression);
    if (!(collectionWithoutParens instanceof IdentifierTree
        || collectionWithoutParens instanceof MemberSelectTree)) {
      return Set.of();
    }

    // Validate the loop body and recover the last `collection.get(i)` access that represents the
    // iterated element for this loop.
    ExpressionTree collectionElementTree =
        new IndexedLoopBodyScanner(collectionExpression, indexVariable)
            .scanLoopBody(tree.getStatement());
    if (collectionElementTree == null) {
      return Set.of();
    }

    // After the tree match succeeds, recover the CFG blocks of each copy of the loop:  the loop
    // condition, body entry, and loop update.
    Set<Node> conditionNodes = cfg.getNodesCorrespondingToTree(condition);
    Set<Node> updateNodes = cfg.getNodesCorrespondingToTree(update.getExpression());
    Set<Node> iteratedElementNodes = cfg.getNodesCorrespondingToTree(collectionElementTree);
    if (conditionNodes == null || updateNodes == null || iteratedElementNodes == null) {
      return Set.of();
    }
    Tree loopConditionTree = CollectionOwnershipUtils.cfgAssociatedTreeFor(cfg, condition);
    Set<DisposalLoopInfo> result = new LinkedHashSet<>();
    for (Node conditionNode : conditionNodes) {
      if (!(conditionNode.getBlock()
          instanceof SingleSuccessorBlock singleSuccessorLoopConditionBlock)) {
        continue;
      }
      if (!(singleSuccessorLoopConditionBlock.getSuccessor()
          instanceof ConditionalBlock conditionalBlock)) {
        continue;
      }
      // The then-successor is the body-entry block for the matching indexed loop.
      Block loopBodyEntryBlock = conditionalBlock.getThenSuccessor();
      Set<Block> loopBlocks = loopBlocks(loopBodyEntryBlock, singleSuccessorLoopConditionBlock);
      Node updateNode = nodeInBlocks(updateNodes, loopBlocks);
      Node iteratedElementNode = nodeInBlocks(iteratedElementNodes, loopBlocks);
      if (updateNode == null || iteratedElementNode == null) {
        continue;
      }
      Block loopUpdateBlock = updateNode.getBlock();
      if (loopUpdateBlock == null) {
        continue;
      }
      result.add(
          new DisposalLoopInfo(
              collectionExpression,
              collectionElementTree,
              iteratedElementNode,
              loopConditionTree,
              conditionalBlock,
              loopBodyEntryBlock,
              loopUpdateBlock));
    }
    return result;
  }

  /**
   * Returns the blocks of one CFG copy of a loop: the blocks that are reachable from the loop body
   * entry without passing through the loop condition, and from which the loop condition is
   * reachable.
   *
   * @param bodyEntryBlock the loop body entry block of the copy
   * @param conditionBlock the block that evaluates the loop condition in the copy
   * @return the blocks of the loop body and update of the copy
   */
  private static Set<Block> loopBlocks(Block bodyEntryBlock, @FindDistinct Block conditionBlock) {
    Set<Block> forward = new HashSet<>();
    ArrayDeque<Block> worklist = new ArrayDeque<>();
    worklist.add(bodyEntryBlock);
    while (!worklist.isEmpty()) {
      Block block = worklist.remove();
      if (block == conditionBlock || !forward.add(block)) {
        continue;
      }
      worklist.addAll(block.getSuccessors());
    }
    Set<Block> result = new HashSet<>();
    worklist.addAll(conditionBlock.getPredecessors());
    while (!worklist.isEmpty()) {
      Block block = worklist.remove();
      if (forward.contains(block) && result.add(block)) {
        worklist.addAll(block.getPredecessors());
      }
    }
    return result;
  }

  /**
   * Returns a node, of the given ones, that is in one of the given blocks.
   *
   * @param nodes CFG nodes
   * @param blocks CFG blocks
   * @return a node of {@code nodes} that is in one of {@code blocks}, or null if there is none
   */
  private static @Nullable Node nodeInBlocks(Set<Node> nodes, Set<Block> blocks) {
    for (Node node : nodes) {
      Block block = node.getBlock();
      if (block != null && blocks.contains(block)) {
        return node;
      }
    }
    return null;
  }

  /**
   * Returns true if the given tree is of the form {@code collection.get(i)}, where {@code i} is the
   * given index variable.
   *
   * @param tree the tree to check
   * @param indexVariable the index variable
   * @return true if the tree is of the form {@code collection.get(i)}
   */
  private boolean isIthCollectionElement(Tree tree, VariableElement indexVariable) {
    ExpressionTree index = coAtf.getListGetIndex(tree);
    if (tree instanceof MethodInvocationTree methodInvocationTree
        && index != null
        && TreeUtils.withoutParens(index) instanceof IdentifierTree
        && isVariable(index, indexVariable)) {
      ExpressionTree methodSelect = methodInvocationTree.getMethodSelect();
      if (methodSelect instanceof MemberSelectTree memberSelectTree) {
        return coAtf.isResourceCollection(memberSelectTree.getExpression());
      }
    }
    return false;
  }

  /**
   * Returns true if {@code expr}, without parentheses, is a use of {@code variable}.
   *
   * @param expr an expression
   * @param variable a variable
   * @return true if {@code expr} is a use of {@code variable}
   */
  private static boolean isVariable(ExpressionTree expr, VariableElement variable) {
    return Objects.equals(variable, TreeUtils.elementFromTree(TreeUtils.withoutParens(expr)));
  }

  /**
   * Returns the index variable if the initializer and update form a canonical zero-based index
   * loop.
   *
   * <p>This checks the {@code int i = 0} and {@code i++}/{@code ++i} parts of the loop header. The
   * index variable must have type {@code int}; a narrower type such as {@code byte} can overflow
   * before the loop reaches the end of the collection.
   *
   * @param initializer the loop initializer
   * @param update the loop update
   * @return the index variable, or {@code null} if the initializer/update do not match
   */
  private @Nullable VariableElement indexVariableIfCanonicalIndexLoop(
      StatementTree initializer, ExpressionStatementTree update) {
    Tree.Kind updateKind = update.getExpression().getKind();
    if (updateKind != Tree.Kind.PREFIX_INCREMENT && updateKind != Tree.Kind.POSTFIX_INCREMENT) {
      return null;
    }

    if (!(initializer instanceof VariableTree initVariable)) {
      return null;
    }
    if (!(update.getExpression() instanceof UnaryTree incrementExpression)) {
      return null;
    }
    if (!(incrementExpression.getExpression() instanceof IdentifierTree updateIdentifier)) {
      return null;
    }

    ExpressionTree initializerValue = initVariable.getInitializer();
    if (!(initializerValue instanceof LiteralTree literalTree)
        || !(literalTree.getValue() instanceof Integer initialValue)
        || initialValue != 0) {
      return null;
    }

    VariableElement indexVariable = TreeUtils.elementFromDeclaration(initVariable);
    if (indexVariable == null
        || indexVariable.asType().getKind() != TypeKind.INT
        || !isVariable(updateIdentifier, indexVariable)) {
      return null;
    }
    return indexVariable;
  }

  /**
   * Returns the collection expression if the loop condition is of the form {@code i <
   * collection.size()} for the given index variable and the receiver {@code collection} is a
   * resource collection.
   *
   * @param condition the loop condition
   * @param indexVariable the validated loop index variable
   * @return the collection expression, or {@code null} if the condition does not match
   */
  private @Nullable ExpressionTree resourceCollectionIfConditionMatches(
      BinaryTree condition, VariableElement indexVariable) {
    if (condition.getKind() != Tree.Kind.LESS_THAN) {
      return null;
    }
    if (!(condition.getLeftOperand() instanceof IdentifierTree conditionIdentifier)) {
      return null;
    }
    if (!isVariable(conditionIdentifier, indexVariable)) {
      return null;
    }
    if (!(condition.getRightOperand() instanceof MethodInvocationTree)
        || !coAtf.isSizeCall(condition.getRightOperand())) {
      return null;
    }

    ExpressionTree methodSelect =
        ((MethodInvocationTree) condition.getRightOperand()).getMethodSelect();
    if (!(methodSelect instanceof MemberSelectTree memberSelectTree)) {
      return null;
    }
    if (!coAtf.isResourceCollection(memberSelectTree.getExpression())) {
      return null;
    }
    return memberSelectTree.getExpression();
  }

  /**
   * Checks the body of a potential indexed disposal loop. In addition to the rules of {@link
   * DisposalLoopBodyScanner}, the body must not write to the index variable. The scanner also finds
   * the last {@code collection.get(i)} access, which represents the iterated element.
   */
  private final class IndexedLoopBodyScanner extends DisposalLoopBodyScanner {

    /** The collection expression in the loop header. */
    private final JavaExpression collection;

    /** The index variable declared in the loop header. */
    private final VariableElement indexVariable;

    /** The last matching {@code collection.get(i)} access found in the body. */
    private @Nullable ExpressionTree lastCollectionElementAccess = null;

    /**
     * Creates the {@link IndexedLoopBodyScanner}.
     *
     * @param collectionExpression the collection expression in the loop header
     * @param indexVariable the index variable declared in the loop header
     */
    private IndexedLoopBodyScanner(
        ExpressionTree collectionExpression, VariableElement indexVariable) {
      super(collectionExpression, coAtf, cfg);
      this.collection = JavaExpression.fromTree(collectionExpression);
      this.indexVariable = indexVariable;
    }

    /**
     * Scans the loop body once and returns the last matching element access if the body remains
     * compatible with indexed disposal-loop matching.
     *
     * @param loopBody the loop body to scan
     * @return the last matching {@code collection.get(i)} access, or {@code null} if the body is
     *     rejected or if no matching element access is found
     */
    private @Nullable ExpressionTree scanLoopBody(StatementTree loopBody) {
      return accepts(loopBody) ? lastCollectionElementAccess : null;
    }

    @Override
    public Void visitUnary(UnaryTree tree, Void p) {
      switch (tree.getKind()) {
        case PREFIX_DECREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, POSTFIX_INCREMENT -> {
          if (isVariable(tree.getExpression(), indexVariable)) {
            rejected = true;
          }
        }
        default -> {}
      }
      return super.visitUnary(tree, p);
    }

    @Override
    public Void visitCompoundAssignment(CompoundAssignmentTree tree, Void p) {
      if (isVariable(tree.getVariable(), indexVariable)) {
        rejected = true;
      }
      return super.visitCompoundAssignment(tree, p);
    }

    @Override
    public Void visitAssignment(AssignmentTree tree, Void p) {
      if (isVariable(tree.getVariable(), indexVariable)) {
        rejected = true;
      }
      return super.visitAssignment(tree, p);
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
      if (isIthCollectionElement(tree, indexVariable)) {
        // A local variable in the loop header can shadow a field of the same name in the body, and
        // `other.xs.get(i)` names the same field as `xs.get(i)`, so compare the whole expression.
        ExpressionTree receiver = CollectionOwnershipUtils.referenceExpression(tree);
        if (receiver != null && collection.equals(JavaExpression.fromTree(receiver))) {
          // The last matching access represents the iterated element for this loop.
          lastCollectionElementAccess = tree;
        }
      }
      return super.visitMethodInvocation(tree, p);
    }
  }
}
