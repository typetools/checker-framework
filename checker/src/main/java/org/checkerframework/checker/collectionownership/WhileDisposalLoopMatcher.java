package org.checkerframework.checker.collectionownership;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.DoWhileLoopTree;
import com.sun.source.tree.EnhancedForLoopTree;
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
import com.sun.source.tree.WhileLoopTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsAnnotatedTypeFactory;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.block.ConditionalBlock;
import org.checkerframework.dataflow.cfg.block.ExceptionBlock;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.javacutil.TreeUtils;

/**
 * Matches {@code while} loops that iterate over elements of a resource collection and produce
 * {@link DisposalLoopInfo}.
 *
 * <p>Supported forms include iterator loops such as {@code while (it.hasNext())} and non-empty
 * collection loops such as {@code while (!queue.isEmpty())}, {@code while (queue.size() > 0)}, and
 * {@code while (0 < queue.size())}. A match requires exactly one extraction call in the loop body,
 * such as {@code it.next()}, {@code queue.poll()}, or {@code queue.removeFirst()}.
 */
final class WhileDisposalLoopMatcher {

  /**
   * Methods that may extract an element in an iterator-header loop like {@code while (it.hasNext())
   * { ... it.next() ... }}.
   */
  private static final Set<String> ITERATOR_EXTRACT_METHODS = Set.of("next");

  /**
   * Methods that may extract an element in a non-empty-collection loop such as {@code while
   * (!c.isEmpty()) { ... c.poll()/pop/removeFirst/... ...}}, including {@code size() > 0} and
   * {@code 0 < size()} variants.
   */
  private static final Set<String> NONEMPTY_EXTRACT_METHODS =
      Set.of("poll", "pollFirst", "pollLast", "remove", "removeFirst", "removeLast", "pop");

  /**
   * Methods other than {@link #ITERATOR_EXTRACT_METHODS} that an iterator loop may call on its
   * iterator. Any other use of the iterator, such as {@code it.forEachRemaining(...)} or passing
   * {@code it} to a method, could advance the iterator past elements that the loop does not dispose
   * of.
   */
  private static final Set<String> ITERATOR_PERMITTED_METHODS = Set.of("hasNext", "remove");

  /**
   * Methods other than {@link #NONEMPTY_EXTRACT_METHODS} and insertion methods that a
   * non-empty-collection loop may call on its collection. Any other use of the collection, such as
   * {@code c.clear()} or passing {@code c} to a method, could remove elements that the loop does
   * not dispose of.
   */
  private static final Set<String> NONEMPTY_PERMITTED_METHODS =
      Set.of(
          "contains",
          "containsAll",
          "element",
          "getFirst",
          "getLast",
          "isEmpty",
          "peek",
          "peekFirst",
          "peekLast",
          "size");

  /** The CO type factory used for collection-ownership queries. */
  private final CollectionOwnershipAnnotatedTypeFactory coAtf;

  /** The RLCC type factory used for declaration lookup. */
  private final RLCCalledMethodsAnnotatedTypeFactory rlccAtf;

  /** The CFG of the method currently being scanned. */
  private final ControlFlowGraph cfg;

  /** Lazily-computed CFG facts for while-loop resolution. */
  private @MonotonicNonNull WhileLoopResolutionCache whileLoopCache;

  /**
   * Creates a matcher for {@code while} disposal loops.
   *
   * @param coAtf the CO type factory
   * @param rlccAtf the RLCC type factory
   * @param cfg the CFG being scanned
   */
  WhileDisposalLoopMatcher(
      CollectionOwnershipAnnotatedTypeFactory coAtf,
      RLCCalledMethodsAnnotatedTypeFactory rlccAtf,
      ControlFlowGraph cfg) {
    this.coAtf = coAtf;
    this.rlccAtf = rlccAtf;
    this.cfg = cfg;
  }

  /**
   * Returns a {@link DisposalLoopInfo} for each CFG copy of the {@code while} loop {@code tree}, if
   * the loop matches one of the supported header forms and has exactly one compatible extraction in
   * its body.
   *
   * <p>A loop can have several CFG copies, because the CFG copies a {@code finally} block for each
   * way of leaving its {@code try} block; see {@link EnhancedForDisposalLoopMatcher#match}.
   *
   * <p>For example:
   *
   * <pre>{@code
   * while (it.hasNext()) {
   *   Resource resource = it.next();
   *   resource.close();
   * }
   * }</pre>
   *
   * and:
   *
   * <pre>{@code
   * while (!queue.isEmpty()) {
   *   queue.removeFirst().close();
   * }
   * }</pre>
   *
   * @param tree the while-loop to inspect
   * @return a disposal loop info for each CFG copy of the loop, or an empty set if the loop does
   *     not match
   */
  Set<DisposalLoopInfo> match(WhileLoopTree tree) {
    ExpressionTree conditionWithoutParens = TreeUtils.withoutParens(tree.getCondition());
    WhileHeaderInfo headerMatch = matchWhileHeader(conditionWithoutParens, tree);
    if (headerMatch == null) {
      return Set.of();
    }

    // Validate the loop body and recover the unique extraction call that represents the iterated
    // element for this loop.
    MethodInvocationTree extractionCall =
        new WhileBodyScanner(
                headerMatch.headerVarElement,
                headerMatch.isIteratorLoop,
                headerMatch.collectionElement,
                JavaExpression.fromTree(headerMatch.collectionTree),
                headerMatch.collectionIsFieldOfThis,
                headerMatch.allowedExtractMethods)
            .scanLoopBody(tree.getStatement());
    if (extractionCall == null) {
      return Set.of();
    }

    Set<Node> conditionNodes = cfg.getNodesCorrespondingToTree(conditionWithoutParens);
    Set<Node> extractionNodes = cfg.getNodesCorrespondingToTree(extractionCall);
    if (conditionNodes == null || extractionNodes == null) {
      return Set.of();
    }
    Tree loopConditionTree =
        CollectionOwnershipUtils.cfgAssociatedTreeFor(cfg, conditionWithoutParens);

    // After the tree match succeeds, recover the CFG blocks of each copy of the loop: the loop
    // condition, body entry, and loop back edge.
    Set<DisposalLoopInfo> result = new LinkedHashSet<>();
    Set<ConditionalBlock> seenConditionalBlocks = new HashSet<>();
    for (Node conditionNode : conditionNodes) {
      Block conditionBlock = conditionNode.getBlock();
      if (conditionBlock == null) {
        continue;
      }

      ConditionalBlock conditionalBlock = findImmediateConditionalSuccessor(conditionBlock);
      if (conditionalBlock == null) {
        // Some while-loop conditions are represented through exception blocks before reaching the
        // actual conditional branch. Retry from the peeled predecessor.
        Block peeledPredecessor = peelExceptionBlocksToPredecessor(conditionBlock);
        if (peeledPredecessor != null) {
          conditionalBlock = findImmediateConditionalSuccessor(peeledPredecessor);
        }
      }
      if (conditionalBlock == null || !seenConditionalBlocks.add(conditionalBlock)) {
        continue;
      }

      Block loopBodyEntryBlock = conditionalBlock.getThenSuccessor();
      LoopBlocks loopBlocks =
          chooseLoop(loopBodyEntryBlock, conditionalBlock, getOrCreateWhileLoopCache());
      if (loopBlocks == null) {
        continue;
      }

      // The extraction call in this copy of the loop.
      Node iteratedElementNode = null;
      for (Node extractionNode : extractionNodes) {
        Block extractionBlock = extractionNode.getBlock();
        if (extractionBlock != null && loopBlocks.blocks().contains(extractionBlock)) {
          iteratedElementNode = extractionNode;
          break;
        }
      }
      if (iteratedElementNode == null) {
        continue;
      }

      result.add(
          new DisposalLoopInfo(
              headerMatch.collectionTree,
              extractionCall,
              iteratedElementNode,
              loopConditionTree,
              conditionalBlock,
              loopBodyEntryBlock,
              loopBlocks.updateBlock()));
    }
    return result;
  }

  /**
   * Matches supported {@code while} header forms and returns the recovered {@link WhileHeaderInfo}.
   *
   * <p>Supported header shapes are:
   *
   * <ul>
   *   <li>{@code it.hasNext()}
   *   <li>{@code !collection.isEmpty()}
   *   <li>{@code collection.size() > 0}
   *   <li>{@code 0 < collection.size()}
   * </ul>
   *
   * @param condition the while-loop condition with parentheses removed
   * @param loop the while loop whose condition is {@code condition}
   * @return the recovered header facts, or {@code null} if the header is unsupported
   */
  private @Nullable WhileHeaderInfo matchWhileHeader(ExpressionTree condition, WhileLoopTree loop) {
    if (condition instanceof MethodInvocationTree methodInvocationTree) {
      return matchIteratorHeaderInfo(methodInvocationTree, loop);
    }

    if (condition instanceof UnaryTree unaryTree
        && condition.getKind() == Tree.Kind.LOGICAL_COMPLEMENT) {
      ExpressionTree inner = TreeUtils.withoutParens(unaryTree.getExpression());
      WhileHeaderInfo headerMatch = matchNonEmptyFromExpr(inner);
      if (headerMatch != null) {
        return headerMatch;
      }
    }

    if (condition instanceof BinaryTree binaryTree) {
      return matchNonEmptyFromSize(binaryTree);
    }

    return null;
  }

  /**
   * Matches an iterator header of the form {@code while (it.hasNext())} and extracts corresponding
   * {@link WhileHeaderInfo}.
   *
   * @param invocation the candidate header invocation
   * @param loop the while loop whose condition is {@code invocation}
   * @return the recovered header facts, or {@code null} if the header does not match
   */
  private @Nullable WhileHeaderInfo matchIteratorHeaderInfo(
      MethodInvocationTree invocation, WhileLoopTree loop) {
    if (!coAtf.isIteratorHasNextCall(invocation)) {
      return null;
    }
    ExpressionTree receiver = receiverOfInvocation(invocation);
    if (receiver == null) {
      return null;
    }
    receiver = TreeUtils.withoutParens(receiver);
    if (!(receiver instanceof IdentifierTree)) {
      return null;
    }
    Element iteratorElement = TreeUtils.elementFromTree(receiver);
    if (iteratorElement == null) {
      return null;
    }

    ExpressionTree collectionTree = recoverCollectionFromIteratorReceiver(receiver, loop);
    if (collectionTree == null) {
      return null;
    }

    return new WhileHeaderInfo(
        collectionTree,
        CollectionOwnershipUtils.getElementFromExpressionTree(collectionTree),
        CollectionOwnershipUtils.isOwningCollectionFieldOfThis(collectionTree, coAtf),
        iteratorElement,
        true,
        ITERATOR_EXTRACT_METHODS);
  }

  /**
   * Matches a non-empty {@code while} condition of the form {@code !collection.isEmpty()} and
   * extracts corresponding {@link WhileHeaderInfo}.
   *
   * @param expression the expression under the logical complement
   * @return the recovered header facts, or {@code null} if the expression does not match
   */
  private @Nullable WhileHeaderInfo matchNonEmptyFromExpr(ExpressionTree expression) {
    if (!(expression instanceof MethodInvocationTree methodInvocationTree)) {
      return null;
    }
    if (!isIsEmptyCall(methodInvocationTree)) {
      return null;
    }

    ExpressionTree receiver = receiverOfInvocation(methodInvocationTree);
    if (receiver == null) {
      return null;
    }
    return nonEmptyHeaderMatch(receiver);
  }

  /**
   * Matches a non-empty collection condition of the form {@code collection.size() > 0} or {@code 0
   * < collection.size()} and returns corresponding {@link WhileHeaderInfo}.
   *
   * @param condition the binary condition
   * @return the recovered header facts, or {@code null} if the expression does not match
   */
  private @Nullable WhileHeaderInfo matchNonEmptyFromSize(BinaryTree condition) {
    Tree.Kind kind = condition.getKind();
    if (kind != Tree.Kind.GREATER_THAN && kind != Tree.Kind.LESS_THAN) {
      return null;
    }

    ExpressionTree left = TreeUtils.withoutParens(condition.getLeftOperand());
    ExpressionTree right = TreeUtils.withoutParens(condition.getRightOperand());

    MethodInvocationTree sizeCall = null;
    LiteralTree zeroLiteral = null;

    if (kind == Tree.Kind.GREATER_THAN) {
      if (left instanceof MethodInvocationTree leftInvocation
          && right instanceof LiteralTree rightLiteral) {
        sizeCall = leftInvocation;
        zeroLiteral = rightLiteral;
      }
    } else {
      if (left instanceof LiteralTree leftLiteral
          && right instanceof MethodInvocationTree rightInvocation) {
        sizeCall = rightInvocation;
        zeroLiteral = leftLiteral;
      }
    }

    if (sizeCall == null || zeroLiteral == null) {
      return null;
    }

    Object zeroValue = zeroLiteral.getValue();
    if (!(zeroValue instanceof Integer intZeroVal) || intZeroVal != 0) {
      return null;
    }
    if (!coAtf.isSizeCall(sizeCall)) {
      return null;
    }

    ExpressionTree receiver = receiverOfInvocation(sizeCall);
    if (receiver == null) {
      return null;
    }
    return nonEmptyHeaderMatch(receiver);
  }

  /**
   * Builds a {@link WhileHeaderInfo} once {@link #matchNonEmptyFromExpr(ExpressionTree)} or {@link
   * #matchNonEmptyFromSize(BinaryTree)} has already matched a non-empty collection header condition
   * such as {@code !c.isEmpty()}, {@code c.size() > 0}, or {@code 0 < c.size()}.
   *
   * @param receiver the receiver checked by the non-empty header
   * @return the recovered header facts, or {@code null} if the receiver is not a resource
   *     collection
   */
  private @Nullable WhileHeaderInfo nonEmptyHeaderMatch(ExpressionTree receiver) {
    ExpressionTree collectionTree = referenceExpressionIfNotView(receiver);
    if (collectionTree == null) {
      return null;
    }
    // The collection must be a variable or field, not the result of an unqualified call.
    if (!(TreeUtils.elementFromTree(collectionTree) instanceof VariableElement collectionElement)) {
      return null;
    }
    if (!coAtf.isResourceCollection(collectionTree)) {
      return null;
    }

    // A loop that empties the collection also disposes of inserted elements, so it does not need to
    // know whether the collection is a field of `this`.
    return new WhileHeaderInfo(
        collectionTree,
        collectionElement,
        false,
        collectionElement,
        false,
        NONEMPTY_EXTRACT_METHODS);
  }

  /**
   * Returns whether the given invocation is an {@code isEmpty()} call with no arguments.
   *
   * @param invocation a method invocation
   * @return true if {@code invocation} is an {@code isEmpty()} call with no arguments
   */
  private boolean isIsEmptyCall(MethodInvocationTree invocation) {
    ExpressionTree methodSelect = invocation.getMethodSelect();
    if (!(methodSelect instanceof MemberSelectTree memberSelectTree)) {
      return false;
    }
    return memberSelectTree.getIdentifier().contentEquals("isEmpty")
        && invocation.getArguments().isEmpty();
  }

  /**
   * Returns the explicit receiver of the given invocation, if present.
   *
   * @param invocation a method invocation
   * @return the explicit receiver, or {@code null} if none exists
   */
  private @Nullable ExpressionTree receiverOfInvocation(MethodInvocationTree invocation) {
    ExpressionTree methodSelect = invocation.getMethodSelect();
    if (methodSelect instanceof MemberSelectTree memberSelectTree) {
      return memberSelectTree.getExpression();
    }
    return null;
  }

  /**
   * Recovers the collection expression from an iterator receiver in a header such as {@code while
   * (it.hasNext())}.
   *
   * <p>This only recognizes local iterator variables initialized directly by {@code
   * collection.iterator()} and declared right before the loop, so that no element is taken from the
   * iterator before the loop starts.
   *
   * @param iteratorReceiver the iterator receiver expression
   * @param loop the while loop whose header uses {@code iteratorReceiver}
   * @return the collection expression, or {@code null} if it cannot be recovered
   */
  private @Nullable ExpressionTree recoverCollectionFromIteratorReceiver(
      ExpressionTree iteratorReceiver, WhileLoopTree loop) {
    Element iteratorElement = TreeUtils.elementFromTree(iteratorReceiver);
    if (!(iteratorElement instanceof VariableElement)) {
      return null;
    }
    if (iteratorElement.getKind() != ElementKind.LOCAL_VARIABLE) {
      return null;
    }

    // Disposal loop matching runs during RLCCalledMethodsAnnotatedTypeFactory#postCFGConstruction,
    // before the Collection Ownership type factory's root is set to the current compilation unit.
    // So only the RLCC type factory can look up the declaration.
    Tree declaration = rlccAtf.declarationFromElement(iteratorElement);
    if (!(declaration instanceof VariableTree variableTreeDeclaration)) {
      return null;
    }
    if (!isStatementRightBefore(variableTreeDeclaration, loop)) {
      return null;
    }

    ExpressionTree initializer = variableTreeDeclaration.getInitializer();
    if (!(initializer instanceof MethodInvocationTree initializerCall)) {
      return null;
    }

    ExpressionTree methodSelect = initializerCall.getMethodSelect();
    if (!(methodSelect instanceof MemberSelectTree memberSelectTree)) {
      return null;
    }
    if (!memberSelectTree.getIdentifier().contentEquals("iterator")
        || !initializerCall.getArguments().isEmpty()) {
      return null;
    }

    ExpressionTree collectionExpression = memberSelectTree.getExpression();
    if (!coAtf.isResourceCollection(collectionExpression)) {
      return null;
    }
    return referenceExpressionIfNotView(collectionExpression);
  }

  /**
   * Returns the given collection expression, without parentheses, if {@link
   * CollectionOwnershipUtils#referenceExpression} maps it to itself, as for a variable or a field
   * access. Otherwise returns null. In particular, this rejects a view such as {@code
   * list.subList(0, 1)}, which {@code referenceExpression} maps to {@code list}: iterating over a
   * view does not dispose of all of the receiver's elements.
   *
   * @param collectionExpression a collection expression
   * @return {@code collectionExpression} without parentheses, or null if it does not refer directly
   *     to the collection
   */
  private static @Nullable ExpressionTree referenceExpressionIfNotView(
      ExpressionTree collectionExpression) {
    return referenceExpressionIfIdentity(TreeUtils.withoutParens(collectionExpression));
  }

  /**
   * Returns {@code expression} if {@link CollectionOwnershipUtils#referenceExpression} maps it to
   * itself, and otherwise null.
   *
   * @param expression an expression without parentheses
   * @return {@code expression}, or null if {@code referenceExpression} does not map it to itself
   */
  private static @Nullable ExpressionTree referenceExpressionIfIdentity(
      @FindDistinct ExpressionTree expression) {
    ExpressionTree reference = CollectionOwnershipUtils.referenceExpression(expression);
    return reference == expression ? reference : null;
  }

  /**
   * Returns true if {@code statement} is the statement right before {@code loop} in the same block.
   *
   * @param statement a statement
   * @param loop a while loop
   * @return true if {@code statement} immediately precedes {@code loop} in the same block
   */
  private boolean isStatementRightBefore(
      @FindDistinct StatementTree statement, WhileLoopTree loop) {
    TreePath loopPath = rlccAtf.getPath(loop);
    TreePath parentPath = loopPath == null ? null : loopPath.getParentPath();
    if (parentPath == null || !(parentPath.getLeaf() instanceof BlockTree block)) {
      return false;
    }
    List<? extends StatementTree> statements = block.getStatements();
    int loopIndex = statements.indexOf(loop);
    return loopIndex > 0 && statements.get(loopIndex - 1) == statement;
  }

  /**
   * Returns whether the given invocation is an allowed extraction call on the matched header
   * variable.
   *
   * @param invocation a method invocation
   * @param headerVarElement the iterator or collection variable constrained by the header
   * @param allowedExtractMethods extraction methods permitted by the matched header form
   * @return true if {@code invocation} is an allowed extraction call on {@code headerVarElement}
   */
  private boolean isExtractionCallOnHeaderVar(
      MethodInvocationTree invocation,
      Element headerVarElement,
      Set<String> allowedExtractMethods) {
    ExpressionTree methodSelect = invocation.getMethodSelect();
    if (!(methodSelect instanceof MemberSelectTree memberSelectTree)) {
      return false;
    }

    String methodName = memberSelectTree.getIdentifier().toString();
    if (!allowedExtractMethods.contains(methodName)) {
      return false;
    }
    if (!invocation.getArguments().isEmpty()) {
      return false;
    }

    ExpressionTree receiver = TreeUtils.withoutParens(memberSelectTree.getExpression());
    if (!(receiver instanceof IdentifierTree || receiver instanceof MemberSelectTree)) {
      return false;
    }
    // Compare elements, not names, so that a field access such as `other.it` does not match a
    // local variable `it`.
    return Objects.equals(headerVarElement, TreeUtils.elementFromTree(receiver));
  }

  /**
   * Scans the body of a matched {@code while} loop and checks whether the body is consistent with
   * the loop header.
   *
   * <p>The body is accepted only if it:
   *
   * <ul>
   *   <li>does not overwrite the header variable or the matched collection variable
   *   <li>for an iterator loop, does not insert into or replace elements of the collection (an
   *       iterator might not visit the new elements, as for {@code CopyOnWriteArrayList}), and, if
   *       the collection is an owning collection field of {@code this}, does not call a method
   *       whose {@code @CreatesMustCallFor} target is {@code this}
   *   <li>uses the header variable only as the receiver of a permitted call (see {@link
   *       #isPermittedCallOnHeaderVar}), and not within a lambda or class body
   *   <li>contains exactly one allowed extraction call on the header/collection variable, and that
   *       call is not within a loop nested in the body
   * </ul>
   */
  private final class WhileBodyScanner extends TreeScanner<Void, Void> {

    /** The iterator or collection variable constrained by the loop header. */
    private final Element headerVarElement;

    /**
     * True if the header form is {@code while (it.hasNext())}, false if it is a
     * non-empty-collection form such as {@code while (!c.isEmpty())}.
     */
    private final boolean isIteratorLoop;

    /**
     * The declaration of the iterated collection variable or field, if one exists. A write to it
     * invalidates the match. In an iterator loop, a call that inserts into or replaces elements of
     * it also invalidates the match.
     */
    private final @Nullable Element collectionElement;

    /**
     * The iterated collection. In an iterator loop, a call whose {@code @CreatesMustCallFor} target
     * is the collection might insert into it.
     */
    private final JavaExpression collectionExpression;

    /**
     * True if this is an iterator loop over an owning collection field of {@code this}, which a
     * call whose {@code @CreatesMustCallFor} target is {@code this} might insert into.
     */
    private final boolean collectionIsFieldOfThis;

    /** Extraction methods allowed by the matched header form. */
    private final Set<String> allowedExtractMethods;

    /**
     * Whether the loop body has been rejected. The loop is rejected if it overwrites the
     * header/collection variable, or does zero/more than one extraction call.
     */
    private boolean illegal = false;

    /** Number of extraction calls found so far. */
    private int extractionCount = 0;

    /** The unique extraction call, if one has been found so far. */
    private @Nullable MethodInvocationTree extractionCall = null;

    /** The number of loops within the loop body that enclose the tree being scanned. */
    private int nestedLoopDepth = 0;

    /**
     * Creates a {@link WhileBodyScanner}.
     *
     * @param headerVarElement the iterator or collection variable constrained by the header
     * @param isIteratorLoop true if the header form is {@code while (it.hasNext())}
     * @param collectionElement the declaration of the iterated collection variable or field, if one
     *     exists
     * @param collectionExpression the iterated collection
     * @param collectionIsFieldOfThis true if this is an iterator loop over an owning collection
     *     field of {@code this}
     * @param allowedExtractMethods extraction methods allowed by the matched header form
     */
    private WhileBodyScanner(
        Element headerVarElement,
        boolean isIteratorLoop,
        @Nullable Element collectionElement,
        JavaExpression collectionExpression,
        boolean collectionIsFieldOfThis,
        Set<String> allowedExtractMethods) {
      this.headerVarElement = headerVarElement;
      this.isIteratorLoop = isIteratorLoop;
      this.collectionElement = collectionElement;
      this.collectionExpression = collectionExpression;
      this.collectionIsFieldOfThis = collectionIsFieldOfThis;
      this.allowedExtractMethods = allowedExtractMethods;
    }

    /**
     * Scans the loop body once and returns the unique extraction call as the iterated element.
     *
     * @param loopBody the loop body to scan
     * @return the unique allowed extraction call, or {@code null} if the body writes to the header
     *     variable or matched collection variable, contains no extraction, or contains more than
     *     one extraction
     */
    private @Nullable MethodInvocationTree scanLoopBody(StatementTree loopBody) {
      super.scan(loopBody, null);
      if (illegal || extractionCount != 1) {
        return null;
      }
      return extractionCall;
    }

    /**
     * Rejects a loop body that writes to the header variable or the collection variable. Compares
     * declarations, not names, so that a write to a field {@code this.resources} does not reject a
     * loop over a parameter {@code resources} that shadows it.
     *
     * @param lhs the assignment target
     */
    private void markWriteIfTargetsHeaderOrCollection(ExpressionTree lhs) {
      Element assignedVariable = CollectionOwnershipUtils.getElementFromExpressionTree(lhs);
      if (assignedVariable == null) {
        return;
      }
      if (assignedVariable.equals(headerVarElement)
          || Objects.equals(assignedVariable, collectionElement)) {
        illegal = true;
      }
    }

    /**
     * Records one allowed extraction call found in the given expression.
     *
     * @param expression the candidate extraction expression
     */
    private void recordExtractionIfAny(ExpressionTree expression) {
      ExpressionTree expressionWithoutParens = TreeUtils.withoutParens(expression);
      if (!(expressionWithoutParens instanceof MethodInvocationTree methodInvocationTree)) {
        return;
      }
      if (!isExtractionCallOnHeaderVar(
          methodInvocationTree, headerVarElement, allowedExtractMethods)) {
        return;
      }

      extractionCount++;
      if (extractionCount > 1 || nestedLoopDepth > 0) {
        // More than one extraction, or an extraction in a nested loop, means this iteration can
        // advance through more than one element, so the loop no longer corresponds to a single
        // iterated element.
        illegal = true;
        return;
      }
      extractionCall = methodInvocationTree;
    }

    /**
     * Returns true if {@code expression} refers to the header variable.
     *
     * @param expression an expression
     * @return true if {@code expression} refers to the header variable
     */
    private boolean refersToHeaderVar(ExpressionTree expression) {
      return Objects.equals(
          TreeUtils.elementFromTree(TreeUtils.withoutParens(expression)), headerVarElement);
    }

    /**
     * Returns true if {@code invocation}, whose receiver is the header variable, is permitted in
     * the loop body. A permitted call is an allowed extraction call, or a call that neither
     * advances the iterator nor removes elements from the collection without returning them.
     *
     * @param invocation a method invocation whose receiver is the header variable
     * @return true if {@code invocation} is permitted in the loop body
     */
    private boolean isPermittedCallOnHeaderVar(MethodInvocationTree invocation) {
      if (isExtractionCallOnHeaderVar(invocation, headerVarElement, allowedExtractMethods)) {
        return true;
      }
      ExecutableElement method = TreeUtils.elementFromUse(invocation);
      String methodName = method.getSimpleName().toString();
      if (isIteratorLoop) {
        return ITERATOR_PERMITTED_METHODS.contains(methodName)
            && invocation.getArguments().isEmpty();
      } else {
        // The loop runs until the collection is empty, so it also disposes of inserted elements.
        return NONEMPTY_PERMITTED_METHODS.contains(methodName)
            || coAtf.isCreatesCollectionObligationMethod(method);
      }
    }

    @Override
    public Void visitCompoundAssignment(CompoundAssignmentTree tree, Void p) {
      markWriteIfTargetsHeaderOrCollection(tree.getVariable());
      if (illegal) {
        return null;
      }
      return super.visitCompoundAssignment(tree, p);
    }

    @Override
    public Void visitAssignment(AssignmentTree tree, Void p) {
      // Reassigning the header/collection variable breaks the link between the loop header and the
      // extraction expected in the body.
      markWriteIfTargetsHeaderOrCollection(tree.getVariable());
      if (illegal) {
        return null;
      }
      return super.visitAssignment(tree, p);
    }

    /**
     * Rejects a loop body that inserts into or replaces elements of the iterated collection, in an
     * iterator loop. (In a loop that empties the collection, the loop also disposes of inserted
     * elements.) If the collection is an owning collection field of {@code this}, a call whose
     * {@code @CreatesMustCallFor} target is {@code this}, such as a helper that adds to the field,
     * might insert into it.
     *
     * @param invocation a method invocation in the loop body
     */
    private void markMutationOfIteratedCollection(MethodInvocationTree invocation) {
      if (!isIteratorLoop) {
        return;
      }
      if (collectionElement != null
          && CollectionOwnershipUtils.insertsIntoOrReplacesElementsOf(
              invocation, collectionElement, coAtf)) {
        illegal = true;
      }
      if (collectionIsFieldOfThis
          && CollectionOwnershipUtils.createsMustCallForThis(invocation, cfg, coAtf)) {
        illegal = true;
      }
      MethodInvocationNode node =
          CollectionOwnershipUtils.methodInvocationNodeForTree(cfg, invocation);
      if (node != null && coAtf.getCreatesMustCallForTargets(node).contains(collectionExpression)) {
        illegal = true;
      }
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
      markMutationOfIteratedCollection(tree);
      if (illegal) {
        return null;
      }
      ExpressionTree receiver = receiverOfInvocation(tree);
      if (receiver != null && refersToHeaderVar(receiver)) {
        if (!isPermittedCallOnHeaderVar(tree)) {
          illegal = true;
          return null;
        }
        recordExtractionIfAny(tree);
        // Do not scan the receiver: it is a permitted use of the header variable.
        scan(tree.getTypeArguments(), p);
        scan(tree.getArguments(), p);
        return null;
      }
      return super.visitMethodInvocation(tree, p);
    }

    @Override
    public Void visitIdentifier(IdentifierTree tree, Void p) {
      // Any use of the header variable other than as the receiver of a permitted call, such as
      // passing it to a method or aliasing it, might advance the iterator or empty the collection.
      if (Objects.equals(TreeUtils.elementFromTree(tree), headerVarElement)) {
        illegal = true;
        return null;
      }
      return super.visitIdentifier(tree, p);
    }

    @Override
    public Void visitMemberSelect(MemberSelectTree tree, Void p) {
      // See visitIdentifier.
      if (Objects.equals(TreeUtils.elementFromUse(tree), headerVarElement)) {
        illegal = true;
        return null;
      }
      return super.visitMemberSelect(tree, p);
    }

    @Override
    public Void visitWhileLoop(WhileLoopTree tree, Void p) {
      nestedLoopDepth++;
      try {
        return super.visitWhileLoop(tree, p);
      } finally {
        nestedLoopDepth--;
      }
    }

    @Override
    public Void visitDoWhileLoop(DoWhileLoopTree tree, Void p) {
      nestedLoopDepth++;
      try {
        return super.visitDoWhileLoop(tree, p);
      } finally {
        nestedLoopDepth--;
      }
    }

    @Override
    public Void visitForLoop(ForLoopTree tree, Void p) {
      nestedLoopDepth++;
      try {
        return super.visitForLoop(tree, p);
      } finally {
        nestedLoopDepth--;
      }
    }

    @Override
    public Void visitEnhancedForLoop(EnhancedForLoopTree tree, Void p) {
      nestedLoopDepth++;
      try {
        return super.visitEnhancedForLoop(tree, p);
      } finally {
        nestedLoopDepth--;
      }
    }

    @Override
    public Void visitUnary(UnaryTree tree, Void p) {
      switch (tree.getKind()) {
        case PREFIX_DECREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, POSTFIX_INCREMENT -> {
          if (Objects.equals(
              headerVarElement,
              CollectionOwnershipUtils.getElementFromExpressionTree(tree.getExpression()))) {
            illegal = true;
            return null;
          }
        }
        default -> {}
      }
      return super.visitUnary(tree, p);
    }

    @Override
    public Void visitLambdaExpression(LambdaExpressionTree tree, Void p) {
      // A lambda body is not executed as part of the enclosing loop body, so an extraction in it
      // does not count. But the lambda might be run any number of times, so it must not use the
      // header variable at all, nor insert into the iterated collection.
      if (referencesElement(tree, headerVarElement)) {
        illegal = true;
        return null;
      }
      markMutationInNestedBody(tree);
      return null;
    }

    @Override
    public Void visitClass(ClassTree tree, Void p) {
      // Treat local and anonymous class bodies the same way as lambdas.
      if (referencesElement(tree, headerVarElement)) {
        illegal = true;
        return null;
      }
      markMutationInNestedBody(tree);
      return null;
    }

    /**
     * Sets {@link #illegal} if {@code nested}, a lambda or a class body in the loop body, contains
     * a call that inserts into or replaces elements of the iterated collection, in an iterator
     * loop. The loop body might run the lambda or a method of the class.
     *
     * @param nested a lambda or a class body in the loop body
     */
    private void markMutationInNestedBody(Tree nested) {
      new TreeScanner<Void, Void>() {
        @Override
        public Void visitMethodInvocation(MethodInvocationTree invocation, Void p) {
          markMutationOfIteratedCollection(invocation);
          return super.visitMethodInvocation(invocation, p);
        }
      }.scan(nested, null);
    }

    @Override
    public Void scan(@Nullable Tree tree, Void p) {
      // Short-circuit if the body has been rejected.
      if (illegal || tree == null) {
        return null;
      }
      return super.scan(tree, p);
    }

    @Override
    public Void scan(@Nullable Iterable<? extends Tree> trees, Void p) {
      if (illegal || trees == null) {
        return null;
      }
      return super.scan(trees, p);
    }
  }

  /**
   * Returns true if {@code tree} contains a reference to {@code element}.
   *
   * @param tree a tree
   * @param element an element
   * @return true if {@code tree} contains a reference to {@code element}
   */
  private static boolean referencesElement(Tree tree, @FindDistinct Element element) {
    Boolean result =
        new TreeScanner<Boolean, Void>() {
          @Override
          public Boolean visitIdentifier(IdentifierTree t, Void p) {
            return TreeUtils.elementFromTree(t) == element;
          }

          @Override
          public Boolean visitMemberSelect(MemberSelectTree t, Void p) {
            if (TreeUtils.elementFromUse(t) == element) {
              return true;
            }
            return super.visitMemberSelect(t, p);
          }

          @Override
          public Boolean reduce(@Nullable Boolean r1, @Nullable Boolean r2) {
            return Boolean.TRUE.equals(r1) || Boolean.TRUE.equals(r2);
          }
        }.scan(tree, null);
    return Boolean.TRUE.equals(result);
  }

  /**
   * Returns the conditional successor reached immediately from the given block, if one is visible.
   *
   * @param block a CFG block
   * @return the immediate conditional successor of {@code block}, or {@code null} if none is found
   */
  private @Nullable ConditionalBlock findImmediateConditionalSuccessor(Block block) {
    for (Block successor : block.getSuccessors()) {
      if (successor instanceof ConditionalBlock conditionalBlock) {
        return conditionalBlock;
      }
    }
    return null;
  }

  /**
   * Walks backward through exception blocks amd returns the predecessor block that is not an {@link
   * ExceptionBlock}.
   *
   * @param block a CFG block
   * @return a predecessor block to retry from, or {@code null} if no such block is found
   */
  private @Nullable Block peelExceptionBlocksToPredecessor(Block block) {
    Block currentBlock = block;
    Set<Block> visitedBlocks = new HashSet<>();
    while (currentBlock instanceof ExceptionBlock && visitedBlocks.add(currentBlock)) {
      Set<Block> predecessors = currentBlock.getPredecessors();
      if (predecessors.size() != 1) {
        break;
      }
      Block predecessor = predecessors.iterator().next();
      if (predecessor == null) {
        break;
      }
      currentBlock = predecessor;
    }
    return currentBlock;
  }

  /**
   * The blocks of one CFG copy of a matched while loop.
   *
   * @param updateBlock the loop-update block: the target of the loop's back edges
   * @param blocks the blocks of the loop
   */
  private record LoopBlocks(Block updateBlock, Set<Block> blocks) {}

  /**
   * Chooses the loop-update block and the blocks of a matched while loop. The loop is the smallest
   * one that contains both the body entry and the loop conditional, where a loop is the union of
   * the natural loops of all the back edges to the same target. A {@code continue} statement gives
   * a {@code while} loop a back edge whose natural loop omits the rest of the body.
   *
   * @param bodyEntryBlock the loop body entry block
   * @param conditionalBlock the loop conditional block
   * @param whileLoopCache cached CFG facts for while-loop resolution
   * @return the chosen loop, or {@code null} if none is found
   */
  private @Nullable LoopBlocks chooseLoop(
      Block bodyEntryBlock,
      ConditionalBlock conditionalBlock,
      WhileLoopResolutionCache whileLoopCache) {
    // Map from the target of back edges to the union of their natural loops.
    Map<Block, Set<Block>> loopsByTarget = new LinkedHashMap<>();
    for (WhileLoopResolutionCache.BackEdge backEdge : whileLoopCache.getBackEdges()) {
      loopsByTarget
          .computeIfAbsent(backEdge.targetBlock, k -> new HashSet<>())
          .addAll(whileLoopCache.getNaturalLoopForBackEdge(backEdge));
    }

    LoopBlocks bestLoop = null;
    for (Map.Entry<Block, Set<Block>> entry : loopsByTarget.entrySet()) {
      Set<Block> loop = entry.getValue();
      if (!loop.contains(bodyEntryBlock) || !loop.contains(conditionalBlock)) {
        continue;
      }
      // Prefer the smallest loop, which most closely matches the while loop being resolved.
      if (bestLoop == null || loop.size() < bestLoop.blocks().size()) {
        bestLoop = new LoopBlocks(entry.getKey(), loop);
      }
    }
    return bestLoop;
  }

  /**
   * Returns the cached CFG facts for while-loop resolution, creating them lazily if needed.
   *
   * @return cached CFG facts for while-loop resolution
   */
  private WhileLoopResolutionCache getOrCreateWhileLoopCache() {
    if (whileLoopCache == null) {
      whileLoopCache = new WhileLoopResolutionCache(cfg);
    }
    return whileLoopCache;
  }

  /**
   * Facts recovered from a matched {@code while} loop header.
   *
   * @param collectionTree collection expression whose element obligations may be discharged.
   * @param collectionElement the declaration of the iterated collection variable or field, if one
   *     exists. A write to it invalidates the match.
   * @param collectionIsFieldOfThis true if this is an iterator loop and the collection is an owning
   *     collection field of {@code this}, which a call such as {@code this.add(r)} might insert
   *     into.
   * @param headerVarElement the iterator variable or collection variable constrained by the loop
   *     header.
   * @param isIteratorLoop true if the header form is {@code while (it.hasNext())}, false if it is a
   *     non-empty-collection form such as {@code while (!c.isEmpty())}.
   * @param allowedExtractMethods extraction methods accepted for this matched header.
   */
  private record WhileHeaderInfo(
      ExpressionTree collectionTree,
      @Nullable Element collectionElement,
      boolean collectionIsFieldOfThis,
      Element headerVarElement,
      boolean isIteratorLoop,
      Set<String> allowedExtractMethods) {}

  /** Lazily-computed CFG facts used to resolve matched while loops. */
  private static final class WhileLoopResolutionCache {

    /**
     * A back edge from {@code sourceBlock} to {@code targetBlock}.
     *
     * @param sourceBlock Source block of the back edge.
     * @param targetBlock Target block of the back edge.
     */
    private record BackEdge(Block sourceBlock, Block targetBlock) {}

    /** Reachable CFG blocks in the current method. */
    private final Set<Block> reachableBlocks;

    /** Back edges among {@link #reachableBlocks}. */
    private final List<BackEdge> backEdges;

    /** Natural loops for back edges, computed lazily. */
    private final IdentityHashMap<BackEdge, Set<Block>> naturalLoopsByBackEdge =
        new IdentityHashMap<>();

    /**
     * Creates CFG facts for resolving matched while loops in the given CFG.
     *
     * @param cfg the enclosing method CFG
     */
    private WhileLoopResolutionCache(ControlFlowGraph cfg) {
      Block entryBlock = cfg.getEntryBlock();
      this.reachableBlocks = CollectionOwnershipUtils.reachableFrom(entryBlock);
      this.backEdges = findBackEdges(entryBlock);
    }

    /**
     * Returns the back edges among the reachable blocks in the current CFG.
     *
     * @return the CFG back edges
     */
    private List<BackEdge> getBackEdges() {
      return backEdges;
    }

    /**
     * Returns the natural loop induced by the given back edge, computing it lazily if needed.
     *
     * @param backEdge the back edge
     * @return the natural loop induced by the given back edge
     */
    private Set<Block> getNaturalLoopForBackEdge(BackEdge backEdge) {
      return naturalLoopsByBackEdge.computeIfAbsent(
          backEdge,
          ignored -> naturalLoop(backEdge.sourceBlock, backEdge.targetBlock, reachableBlocks));
    }

    /**
     * Returns the back edges in the current CFG. The edge A -> B is a back edge if a depth-first
     * search from the entry block reaches it while B is still on the search path, that is, B is an
     * ancestor of A.
     *
     * @param entryBlock the CFG entry block
     * @return the CFG back edges
     */
    private static List<BackEdge> findBackEdges(Block entryBlock) {
      List<BackEdge> backEdges = new ArrayList<>();
      Set<Block> visited = new HashSet<>();
      // The current search path, and for each block on it, the successors not yet visited.
      Set<Block> onPath = new HashSet<>();
      Deque<Block> path = new ArrayDeque<>();
      Deque<Iterator<Block>> successorsLeft = new ArrayDeque<>();

      visited.add(entryBlock);
      onPath.add(entryBlock);
      path.push(entryBlock);
      successorsLeft.push(entryBlock.getSuccessors().iterator());
      while (!path.isEmpty()) {
        Block block = path.getFirst();
        Iterator<Block> successors = successorsLeft.getFirst();
        if (!successors.hasNext()) {
          onPath.remove(block);
          path.pop();
          successorsLeft.pop();
          continue;
        }
        Block successor = successors.next();
        if (successor == null) {
          continue;
        }
        if (onPath.contains(successor)) {
          backEdges.add(new BackEdge(block, successor));
        } else if (visited.add(successor)) {
          onPath.add(successor);
          path.push(successor);
          successorsLeft.push(successor.getSuccessors().iterator());
        }
      }
      return backEdges;
    }

    /**
     * Returns the natural loop induced by the back edge {@code sourceBlock -> targetBlock}.
     *
     * @param sourceBlock the source of the back edge
     * @param targetBlock the target of the back edge
     * @param reachableBlocks reachable blocks in the CFG
     * @return the natural loop induced by the back edge
     */
    private static Set<Block> naturalLoop(
        Block sourceBlock, Block targetBlock, Set<Block> reachableBlocks) {
      Set<Block> loopBlocks = new HashSet<>();
      ArrayDeque<Block> stack = new ArrayDeque<>();

      loopBlocks.add(targetBlock);
      if (loopBlocks.add(sourceBlock)) {
        stack.push(sourceBlock);
      }

      while (!stack.isEmpty()) {
        Block block = stack.pop();
        for (Block predecessor : block.getPredecessors()) {
          if (predecessor == null || !reachableBlocks.contains(predecessor)) {
            continue;
          }
          if (loopBlocks.add(predecessor) && !predecessor.equals(targetBlock)) {
            stack.push(predecessor);
          }
        }
      }
      return loopBlocks;
    }
  }
}
