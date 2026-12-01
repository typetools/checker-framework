package org.checkerframework.checker.collectionownership;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Name;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.block.ConditionalBlock;
import org.checkerframework.dataflow.cfg.block.SingleSuccessorBlock;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.util.PurityUtils;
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
   *   <li>initialization must be of the form {@code int i = 0}
   *   <li>condition must be of the form {@code i < collection.size()}
   *   <li>update must be prefix or postfix {@code ++}
   *   <li>no overwrite of the index variable or collection variable in the loop body
   *   <li>no call in the loop body that might mutate the collection: that is, every method that is
   *       invoked on the collection or passed the collection, other than {@code get} and {@code
   *       size}, is side-effect-free
   *   <li>if the collection is an owning collection field of {@code this}, no call in the loop body
   *       whose {@code @CreatesMustCallFor} target is {@code this}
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

    Name indexVariableName = indexVariableNameIfCanonicalIndexLoop(initializer, update);
    if (indexVariableName == null) {
      return Set.of();
    }

    ExpressionTree collectionExpression =
        resourceCollectionIfConditionMatches(binaryTreeCondition, indexVariableName);
    if (collectionExpression == null) {
      return Set.of();
    }
    Name collectionName = CollectionOwnershipUtils.getNameFromExpressionTree(collectionExpression);
    if (collectionName == null) {
      return Set.of();
    }

    boolean collectionIsFieldOfThis =
        coAtf.isOwningCollectionField(collectionExpression)
            && TreeUtils.isSelfAccess(collectionExpression);
    // Validate the loop body and recover the last `collection.get(i)` access that represents the
    // iterated element for this loop.
    ExpressionTree collectionElementTree =
        new LoopBodyScanner(collectionName, indexVariableName, collectionIsFieldOfThis)
            .scanLoopBody(tree.getStatement());
    if (collectionElementTree == null) {
      return Set.of();
    }
    // A local variable in the loop header can shadow a field of the same name in the body, so check
    // that the header and the body use the same collection.
    ExpressionTree bodyCollectionExpr =
        CollectionOwnershipUtils.referenceExpression(collectionElementTree);
    if (bodyCollectionExpr == null
        || !JavaExpression.fromTree(bodyCollectionExpr)
            .equals(JavaExpression.fromTree(collectionExpression))) {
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
   * given index variable name.
   *
   * @param tree the tree to check
   * @param indexVariableName the index variable name
   * @return true if the tree is of the form {@code collection.get(i)}
   */
  private boolean isIthCollectionElement(Tree tree, Name indexVariableName) {
    ExpressionTree index = coAtf.getListGetIndex(tree);
    if (tree instanceof MethodInvocationTree methodInvocationTree
        && index != null
        && TreeUtils.withoutParens(index) instanceof IdentifierTree indexIdentifier
        && indexVariableName == indexIdentifier.getName()) {
      ExpressionTree methodSelect = methodInvocationTree.getMethodSelect();
      if (methodSelect instanceof MemberSelectTree memberSelectTree) {
        return coAtf.isResourceCollection(memberSelectTree.getExpression());
      }
    }
    return false;
  }

  /**
   * Returns the index variable name if the initializer and update form a canonical zero-based index
   * loop.
   *
   * <p>This checks the {@code int i = 0} and {@code i++}/{@code ++i} parts of the loop header.
   *
   * @param initializer the loop initializer
   * @param update the loop update
   * @return the index variable name, or {@code null} if the initializer/update do not match
   */
  private @Nullable Name indexVariableNameIfCanonicalIndexLoop(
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

    Name indexVariableName = initVariable.getName();
    return indexVariableName == updateIdentifier.getName() ? indexVariableName : null;
  }

  /**
   * Returns the collection expression if the loop condition is of the form {@code i <
   * collection.size()} for the given index variable and the receiver {@code collection} is a
   * resource collection.
   *
   * @param condition the loop condition
   * @param indexVariableName the validated loop index variable
   * @return the collection expression, or {@code null} if the condition does not match
   */
  private @Nullable ExpressionTree resourceCollectionIfConditionMatches(
      BinaryTree condition, Name indexVariableName) {
    if (condition.getKind() != Tree.Kind.LESS_THAN) {
      return null;
    }
    if (!(condition.getLeftOperand() instanceof IdentifierTree conditionIdentifier)) {
      return null;
    }
    if (conditionIdentifier.getName() != indexVariableName) {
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
   * Scans an indexed {@code for} loop body, rejecting writes that invalidate the simple
   * indexed-loop model and remembering the last matching {@code collection.get(i)} access.
   */
  private final class LoopBodyScanner extends TreeScanner<Void, Void> {

    /** The collection named in the loop header. */
    private final Name collectionName;

    /** The index variable named in the loop header. */
    private final Name indexVariableName;

    /** True if the collection is an owning collection field of {@code this}. */
    private final boolean collectionIsFieldOfThis;

    /** True if the loop body mutates the collection or index variable. */
    private boolean bodyIsIllegal = false;

    /** The last matching {@code collection.get(i)} access found in the body. */
    private @Nullable ExpressionTree lastCollectionElementAccess = null;

    /**
     * Creates the {@link LoopBodyScanner}.
     *
     * @param collectionName the collection name from the loop header
     * @param indexVariableName the index variable name from the loop header
     * @param collectionIsFieldOfThis true if the collection is an owning collection field of {@code
     *     this}
     */
    private LoopBodyScanner(
        Name collectionName, Name indexVariableName, boolean collectionIsFieldOfThis) {
      this.collectionName = collectionName;
      this.indexVariableName = indexVariableName;
      this.collectionIsFieldOfThis = collectionIsFieldOfThis;
    }

    /**
     * Scans the loop body once and returns the last matching element access if the body remains
     * compatible with indexed disposal-loop matching.
     *
     * @param loopBody the loop body to scan
     * @return the last matching {@code collection.get(i)} access, or {@code null} if the body
     *     writes to the collection or index variable, or if no matching element access is found
     */
    private @Nullable ExpressionTree scanLoopBody(StatementTree loopBody) {
      super.scan(loopBody, null);
      return bodyIsIllegal ? null : lastCollectionElementAccess;
    }

    @Override
    public Void visitUnary(UnaryTree tree, Void p) {
      switch (tree.getKind()) {
        case PREFIX_DECREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, POSTFIX_INCREMENT -> {
          if (CollectionOwnershipUtils.getNameFromExpressionTree(tree.getExpression())
              == indexVariableName) {
            bodyIsIllegal = true;
            return null;
          }
        }
        default -> {}
      }
      return super.visitUnary(tree, p);
    }

    @Override
    public Void visitCompoundAssignment(CompoundAssignmentTree tree, Void p) {
      if (CollectionOwnershipUtils.getNameFromExpressionTree(tree.getVariable())
          == indexVariableName) {
        bodyIsIllegal = true;
        return null;
      }
      return super.visitCompoundAssignment(tree, p);
    }

    @Override
    public Void visitAssignment(AssignmentTree tree, Void p) {
      Name assignedVariable =
          CollectionOwnershipUtils.getNameFromExpressionTree(tree.getVariable());
      // Invalidate if writes to the collection or the loop index variable.
      if (assignedVariable == indexVariableName || assignedVariable == collectionName) {
        bodyIsIllegal = true;
        return null;
      }
      return super.visitAssignment(tree, p);
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
      if (mayMutateCollection(tree)) {
        // For example, `collection.remove(i)` shifts the next element into index `i`, so the loop
        // skips it.
        bodyIsIllegal = true;
        return null;
      }
      if (isIthCollectionElement(tree, indexVariableName)
          && collectionName == CollectionOwnershipUtils.getNameFromExpressionTree(tree)) {
        // The last matching access represents the iterated element for this loop.
        lastCollectionElementAccess = tree;
      }
      return super.visitMethodInvocation(tree, p);
    }

    /**
     * Returns true if the given invocation might mutate the collection: that is, the collection is
     * the receiver or an argument, and the invoked method is not known to be side-effect-free.
     * {@code collection.get(i)} and {@code collection.size()} are always permitted. If the
     * collection is an owning collection field of {@code this}, a call whose
     * {@code @CreatesMustCallFor} target is {@code this} might also mutate it.
     *
     * @param tree a method invocation in the loop body
     * @return true if {@code tree} might mutate the collection
     */
    private boolean mayMutateCollection(MethodInvocationTree tree) {
      if (coAtf.getListGetIndex(tree) != null || coAtf.isSizeCall(tree)) {
        return false;
      }
      if (collectionIsFieldOfThis
          && CollectionOwnershipUtils.anyNodeForTree(cfg, tree) instanceof MethodInvocationNode node
          && coAtf.createsMustCallForThis(node)) {
        return true;
      }
      boolean collectionIsUsed = false;
      ExpressionTree methodSelect = tree.getMethodSelect();
      if (methodSelect instanceof MemberSelectTree memberSelectTree
          && namesCollection(memberSelectTree.getExpression())) {
        collectionIsUsed = true;
      }
      for (ExpressionTree argument : tree.getArguments()) {
        if (namesCollection(argument)) {
          collectionIsUsed = true;
        }
      }
      if (!collectionIsUsed) {
        return false;
      }
      ExecutableElement method = TreeUtils.elementFromUse(tree);
      return !PurityUtils.isSideEffectFree(coAtf, method);
    }

    /**
     * Returns true if {@code expr} is a variable or field access whose name is the collection name.
     *
     * @param expr an expression
     * @return true if {@code expr} names the collection
     */
    private boolean namesCollection(ExpressionTree expr) {
      expr = TreeUtils.withoutParensOrCasts(expr);
      if (!(expr instanceof IdentifierTree || expr instanceof MemberSelectTree)) {
        return false;
      }
      Element elt = TreeUtils.elementFromTree(expr);
      if (elt == null) {
        return false;
      }
      switch (elt.getKind()) {
        case FIELD, LOCAL_VARIABLE, PARAMETER, RESOURCE_VARIABLE -> {
          return elt.getSimpleName() == collectionName;
        }
        default -> {
          return false;
        }
      }
    }

    @Override
    public Void visitLambdaExpression(LambdaExpressionTree tree, Void p) {
      // A lambda body is not executed as part of the enclosing loop body.
      return null;
    }

    @Override
    public Void visitClass(ClassTree tree, Void p) {
      // Skip local and anonymous class bodies for the same reason as lambdas.
      return null;
    }

    @Override
    public Void scan(@Nullable Tree tree, Void p) {
      // Short-circuit the scanner if the collection/index variable is mutated.
      if (bodyIsIllegal) {
        return null;
      }
      return super.scan(tree, p);
    }

    @Override
    public Void scan(@Nullable Iterable<? extends Tree> trees, Void p) {
      if (bodyIsIllegal) {
        return null;
      }
      return super.scan(trees, p);
    }
  }
}
