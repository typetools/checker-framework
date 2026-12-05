package org.checkerframework.checker.collectionownership;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Name;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.resourceleak.ResourceLeakUtils;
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
   *   <li>initialization must be of the form {@code int i = 0}, and {@code i} must have type {@code
   *       int}
   *   <li>condition must be of the form {@code i < collection.size()}
   *   <li>update must be prefix or postfix {@code ++}
   *   <li>no overwrite in the loop body of the index variable, of the collection variable, or of a
   *       variable or field in the collection expression, such as {@code holder} in {@code
   *       holder.items}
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

    VariableElement indexVariable = indexVariableIfCanonicalIndexLoop(initializer, update);
    if (indexVariable == null) {
      return Set.of();
    }

    ExpressionTree collectionExpression =
        resourceCollectionIfConditionMatches(binaryTreeCondition, indexVariable);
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
        new LoopBodyScanner(
                collectionExpression,
                collectionName,
                receiverChainNames(collectionExpression),
                indexVariable,
                collectionIsFieldOfThis)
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
   * Returns the names in the receiver chain of a collection expression, including the name of the
   * collection itself. For example, the result for {@code a.b.items} is {@code a}, {@code b}, and
   * {@code items}, and the result for {@code holder.getItems()} is {@code holder}.
   *
   * @param collectionExpression a collection expression from a loop header
   * @return the names in the receiver chain of {@code collectionExpression}
   */
  private static Set<Name> receiverChainNames(ExpressionTree collectionExpression) {
    Set<Name> result = new HashSet<>();
    ExpressionTree expr = collectionExpression;
    while (true) {
      expr = TreeUtils.withoutParens(expr);
      if (expr instanceof IdentifierTree identifier) {
        result.add(identifier.getName());
        return result;
      } else if (expr instanceof MemberSelectTree memberSelect) {
        if (TreeUtils.elementFromUse(memberSelect).getKind() == ElementKind.FIELD) {
          result.add(memberSelect.getIdentifier());
        }
        expr = memberSelect.getExpression();
      } else if (expr instanceof MethodInvocationTree invocation) {
        expr = invocation.getMethodSelect();
      } else {
        return result;
      }
    }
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
   * Scans an indexed {@code for} loop body, rejecting writes that invalidate the simple
   * indexed-loop model and remembering the last matching {@code collection.get(i)} access.
   *
   * <p>The scanner also examines the bodies of lambdas and of local and anonymous classes in the
   * loop body, because code in them can run during the loop: for example, creating an instance of
   * an anonymous class runs its initializers. A {@code collection.get(i)} access in such a body
   * does not represent the iterated element, so the scanner does not remember it.
   */
  private final class LoopBodyScanner extends TreeScanner<Void, Void> {

    /** The collection expression in the loop header. */
    private final JavaExpression collection;

    /** The type of the collection expression in the loop header. */
    private final TypeMirror collectionType;

    /** The javac type utilities, which can test whether a type is castable to another. */
    private final com.sun.tools.javac.code.Types javacTypes;

    /** The simple name of the collection in the loop header. */
    private final Name collectionName;

    /**
     * The names that the loop body must not assign: the names in the receiver chain of the
     * collection expression, as computed by {@link #receiverChainNames}.
     */
    private final Set<Name> unassignableNames;

    /** The index variable declared in the loop header. */
    private final VariableElement indexVariable;

    /** True if the collection is an owning collection field of {@code this}. */
    private final boolean collectionIsFieldOfThis;

    /** True if the loop body mutates the collection or index variable. */
    private boolean bodyIsIllegal = false;

    /** The number of lambdas and class bodies that enclose the code being scanned. */
    private int nestedBodyDepth = 0;

    /** The last matching {@code collection.get(i)} access found in the body. */
    private @Nullable ExpressionTree lastCollectionElementAccess = null;

    /**
     * Creates the {@link LoopBodyScanner}.
     *
     * @param collectionExpression the collection expression in the loop header
     * @param collectionName the simple name of the collection in the loop header
     * @param unassignableNames the names in the receiver chain of {@code collectionExpression}
     * @param indexVariable the index variable declared in the loop header
     * @param collectionIsFieldOfThis true if the collection is an owning collection field of {@code
     *     this}
     */
    private LoopBodyScanner(
        ExpressionTree collectionExpression,
        Name collectionName,
        Set<Name> unassignableNames,
        VariableElement indexVariable,
        boolean collectionIsFieldOfThis) {
      this.collection = JavaExpression.fromTree(collectionExpression);
      this.collectionType = TreeUtils.typeOf(collectionExpression);
      this.javacTypes =
          com.sun.tools.javac.code.Types.instance(
              ((JavacProcessingEnvironment) coAtf.getProcessingEnv()).getContext());
      this.collectionName = collectionName;
      this.unassignableNames = unassignableNames;
      this.indexVariable = indexVariable;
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
          if (isVariable(tree.getExpression(), indexVariable)) {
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
      if (isVariable(tree.getVariable(), indexVariable)) {
        bodyIsIllegal = true;
        return null;
      }
      return super.visitCompoundAssignment(tree, p);
    }

    @Override
    public Void visitAssignment(AssignmentTree tree, Void p) {
      // Invalidate if writes to the loop index variable, to the collection, or to a receiver of the
      // collection.  For a header collection `holder.items`, the assignment `holder = other`
      // changes which collection the loop iterates over.  Comparison by name is conservative: the
      // assignment `other.items = ...` is rejected because `other` might alias `holder`.
      Name assignedVariable =
          CollectionOwnershipUtils.getNameFromExpressionTree(tree.getVariable());
      if (isVariable(tree.getVariable(), indexVariable)
          || (assignedVariable != null && unassignableNames.contains(assignedVariable))) {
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
      if (nestedBodyDepth == 0 && isIthCollectionElement(tree, indexVariable)) {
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

    /**
     * Returns true if the given invocation might mutate the collection: that is, the collection or
     * an expression that might alias it is the receiver or an argument, and the invoked method is
     * not known to be side-effect-free. {@code collection.get(i)} and {@code collection.size()} are
     * always permitted. If the collection is an owning collection field of {@code this}, a call
     * whose {@code @CreatesMustCallFor} target is {@code this} might also mutate it.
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
          && mightBeCollection(memberSelectTree.getExpression())) {
        collectionIsUsed = true;
      }
      for (ExpressionTree argument : tree.getArguments()) {
        if (mightBeCollection(argument)) {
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
     * Returns true if {@code expr} might evaluate to the collection: that is, it names the
     * collection (see {@link #namesCollection}), or it is a collection whose type is castable to
     * the type of the collection, or its type is a non-collection supertype of the collection's
     * type such as {@code Object}, so it might be an alias of the collection. For example, {@code
     * alias} might be the collection {@code xs} in {@code swapFirstTwo(alias)}, but an expression
     * of type {@code List<String>} cannot be a {@code List<Resource>}. A new object, such as {@code
     * new ArrayList<>(xs)}, is never the collection.
     *
     * @param expr an expression
     * @return true if {@code expr} might evaluate to the collection
     */
    private boolean mightBeCollection(ExpressionTree expr) {
      if (namesCollection(expr)) {
        return true;
      }
      ExpressionTree withoutParensOrCasts = TreeUtils.withoutParensOrCasts(expr);
      if (withoutParensOrCasts instanceof NewClassTree
          || withoutParensOrCasts instanceof LiteralTree) {
        return false;
      }
      TypeMirror exprType = TreeUtils.typeOf(expr);
      if (ResourceLeakUtils.isCollection(exprType, coAtf.getProcessingEnv())) {
        return javacTypes.isCastable((Type) exprType, (Type) collectionType);
      }
      // A non-collection supertype of the collection's type, such as Object, might be an alias.
      return !exprType.getKind().isPrimitive()
          && javacTypes.isSubtype(
              javacTypes.erasure((Type) collectionType), javacTypes.erasure((Type) exprType));
    }

    /**
     * Returns true if {@code expr} names the collection: that is, {@code expr} is a variable or
     * field access whose name is the collection name, or a conditional or assignment expression
     * whose value might be such an access.
     *
     * @param expr an expression
     * @return true if {@code expr} might evaluate to the collection
     */
    private boolean namesCollection(ExpressionTree expr) {
      expr = TreeUtils.withoutParensOrCasts(expr);
      if (expr instanceof ConditionalExpressionTree conditional) {
        return namesCollection(conditional.getTrueExpression())
            || namesCollection(conditional.getFalseExpression());
      }
      if (expr instanceof AssignmentTree assignment) {
        return namesCollection(assignment.getExpression());
      }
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
      nestedBodyDepth++;
      try {
        return super.visitLambdaExpression(tree, p);
      } finally {
        nestedBodyDepth--;
      }
    }

    @Override
    public Void visitClass(ClassTree tree, Void p) {
      nestedBodyDepth++;
      try {
        return super.visitClass(tree, p);
      } finally {
        nestedBodyDepth--;
      }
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
