package org.checkerframework.checker.collectionownership;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Type;
import java.util.Objects;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.mustcall.qual.CreatesMustCallFor;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.resourceleak.MustCallConsistencyAnalyzer;
import org.checkerframework.checker.resourceleak.ResourceLeakUtils;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsAnnotatedTypeFactory;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.util.PurityUtils;
import org.checkerframework.javacutil.InternalUtils;
import org.checkerframework.javacutil.TreeUtils;

/**
 * Checks the body of a potential disposal loop. The loop is not a disposal loop if its body:
 *
 * <ul>
 *   <li>assigns to the variable or field that holds the collection, or
 *   <li>makes a call that might mutate the collection, as {@link #mayMutateCollection} defines it,
 *       or
 *   <li>calls a constructor that might mutate the collection, as {@link
 *       #constructorMayMutateCollection} defines it.
 * </ul>
 *
 * <p>Paths that leave the loop early, such as by a {@code break} or an exception, are handled by
 * {@link MustCallConsistencyAnalyzer#analyzeDisposalLoop}.
 */
class DisposalLoopBodyScanner extends TreeScanner<Void, Void> {

  /** The collection expression in the loop header. */
  private final ExpressionTree collection;

  /** The collection expression in the loop header, as a {@link JavaExpression}. */
  private final JavaExpression collectionExpression;

  /** The type of the collection expression in the loop header. */
  private final TypeMirror collectionType;

  /** True if the collection is an owning collection field of {@code this}. */
  private final boolean collectionIsFieldOfThis;

  /**
   * True if the loop also disposes of the elements that the body inserts into the collection. If
   * so, a call whose {@code @CreatesMustCallFor} target is {@code this} does not break the rules of
   * this class. A subclass whose loop does so sets this field.
   */
  protected boolean loopDisposesOfInsertions = false;

  /**
   * The variable or field that holds the collection, which the loop body must not assign, or null
   * if no variable holds it, as for a method's result.
   */
  private final @Nullable Element collectionVariable;

  /** The javac type utilities, which can test whether a type is castable to another. */
  private final com.sun.tools.javac.code.Types javacTypes;

  /** The CO type factory. */
  private final CollectionOwnershipAnnotatedTypeFactory coAtf;

  /** The CFG that contains the loop. */
  private final ControlFlowGraph cfg;

  /**
   * True if the scanned body breaks one of the rules of this class. A subclass that adds rules sets
   * this field when the body breaks one of them.
   */
  protected boolean rejected = false;

  /**
   * Creates a scanner for the body of a loop over {@code collection}.
   *
   * @param collection the collection expression in the loop header
   * @param coAtf the CO type factory
   * @param cfg the CFG that contains the loop
   */
  DisposalLoopBodyScanner(
      ExpressionTree collection,
      CollectionOwnershipAnnotatedTypeFactory coAtf,
      ControlFlowGraph cfg) {
    this.collection = collection;
    this.collectionExpression = JavaExpression.fromTree(collection);
    this.collectionType = TreeUtils.typeOf(collection);
    this.collectionIsFieldOfThis =
        coAtf.isOwningCollectionField(collection) && TreeUtils.isSelfAccess(collection);
    // After a disposal loop, the checker refines the collection to
    // @OwningCollectionWithoutObligation, so the body must not reassign the variable or field that
    // holds it.  For a loop over a method's result, such as `other.fresh()`, the loop disposes of
    // the result, so reassigning the receiver `other` does not matter.
    this.collectionVariable =
        TreeUtils.withoutParensOrCasts(collection) instanceof MethodInvocationTree
            ? null
            : CollectionOwnershipUtils.getElementFromExpressionTree(collection);
    this.javacTypes =
        com.sun.tools.javac.code.Types.instance(
            InternalUtils.getJavacContext(coAtf.getProcessingEnv()));
    this.coAtf = coAtf;
    this.cfg = cfg;
  }

  /**
   * Scans the loop body and returns true if it follows the rules of this class.
   *
   * @param loopBody the loop body to scan
   * @return true if {@code loopBody} follows the rules of this class
   */
  boolean accepts(Tree loopBody) {
    scan(loopBody, null);
    return !rejected;
  }

  @Override
  public Void scan(@Nullable Tree tree, Void p) {
    // Stop scanning once the body breaks a rule: the rest of the body cannot change the result.
    return rejected ? null : super.scan(tree, p);
  }

  @Override
  public Void visitAssignment(AssignmentTree tree, Void p) {
    Element variable = CollectionOwnershipUtils.getElementFromExpressionTree(tree.getVariable());
    if (collectionVariable != null && Objects.equals(collectionVariable, variable)) {
      rejected = true;
    }
    return super.visitAssignment(tree, p);
  }

  @Override
  public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
    if (mayMutateCollection(tree)) {
      rejected = true;
    }
    return super.visitMethodInvocation(tree, p);
  }

  @Override
  public Void visitNewClass(NewClassTree tree, Void p) {
    if (constructorMayMutateCollection(tree)) {
      rejected = true;
    }
    return super.visitNewClass(tree, p);
  }

  /**
   * Returns true if the given constructor invocation might mutate the collection: that is, the
   * collection or an expression that might alias it is an argument or the enclosing instance, and
   * the invoked constructor is not known to be side-effect-free. For example, {@code new
   * Sorter(items)} might sort {@code items}.
   *
   * @param tree a constructor invocation in the loop body
   * @return true if {@code tree} might mutate the collection
   */
  private boolean constructorMayMutateCollection(NewClassTree tree) {
    ExpressionTree enclosing = tree.getEnclosingExpression();
    boolean takesCollection = enclosing != null && canAliasCollection(enclosing);
    for (ExpressionTree argument : tree.getArguments()) {
      if (canAliasCollection(argument)) {
        takesCollection = true;
      }
    }
    return takesCollection && !PurityUtils.isSideEffectFree(coAtf, TreeUtils.elementFromUse(tree));
  }

  /**
   * Returns true if the given invocation might mutate the collection: that is, the collection or an
   * expression that might alias it is the receiver or an argument, and the invoked method is not
   * known to be side-effect-free. A call that inserts {@code null} is permitted. A call whose
   * {@code @CreatesMustCallFor} target is the collection might also mutate it. If the collection is
   * an owning collection field of {@code this} and {@link #loopDisposesOfInsertions} is false, a
   * call whose {@code @CreatesMustCallFor} target is {@code this} might also mutate it.
   *
   * @param tree a method invocation in the loop body
   * @return true if {@code tree} might mutate the collection
   */
  private boolean mayMutateCollection(MethodInvocationTree tree) {
    MethodInvocationNode node = CollectionOwnershipUtils.methodInvocationNodeForTree(cfg, tree);
    if (node != null) {
      if (coAtf.getCreatesMustCallForTargets(node).contains(collectionExpression)) {
        return true;
      }
      if (collectionIsFieldOfThis
          && !loopDisposesOfInsertions
          && coAtf.createsMustCallForThis(node)) {
        return true;
      }
    } else if (collectionIsFieldOfThis && !loopDisposesOfInsertions) {
      // A call in a lambda or in a local or anonymous class has no node in the loop's CFG, so its
      // @CreatesMustCallFor targets cannot be resolved here.  Assume that a call to any
      // @CreatesMustCallFor method might add to the field.
      ExecutableElement method = TreeUtils.elementFromUse(tree);
      RLCCalledMethodsAnnotatedTypeFactory rlAtf =
          ResourceLeakUtils.getRLCCalledMethodsAnnotatedTypeFactory(coAtf);
      if (rlAtf.getDeclAnnotation(method, CreatesMustCallFor.class) != null
          || rlAtf.getDeclAnnotation(method, CreatesMustCallFor.List.class) != null) {
        return true;
      }
    }
    ExpressionTree receiver = TreeUtils.getReceiverTree(tree);
    boolean takesCollection = receiver != null && canAliasCollection(receiver);
    for (ExpressionTree argument : tree.getArguments()) {
      if (canAliasCollection(argument)) {
        takesCollection = true;
      }
    }
    if (!takesCollection
        || (coAtf.isCreatesCollectionObligationMethod(TreeUtils.elementFromUse(tree))
            && coAtf.insertsNull(tree))) {
      return false;
    }
    return !PurityUtils.isSideEffectFree(coAtf, TreeUtils.elementFromUse(tree));
  }

  /**
   * Returns true if {@code expr} might evaluate to the collection: that is, it names the collection
   * (see {@link #namesCollection}), or it is a collection whose type is castable to the type of the
   * collection, or its type is a non-collection supertype of the collection's type such as {@code
   * Object}, so it might be an alias of the collection. For example, {@code alias} might be the
   * collection {@code xs} in {@code swapFirstTwo(alias)}, but an expression of type {@code
   * List<String>} cannot be a {@code List<Resource>}. A new object, such as {@code new
   * ArrayList<>(xs)}, is never the collection.
   *
   * @param expr an expression
   * @return true if {@code expr} might evaluate to the collection
   */
  private boolean canAliasCollection(ExpressionTree expr) {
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
   * Returns true if {@code expr} names the collection: that is, {@code expr} is a variable or field
   * access of the same variable or field as the collection, or a conditional or assignment
   * expression whose value might be such an access.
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
    return elt instanceof VariableElement
        && Objects.equals(elt, TreeUtils.elementFromTree(collection));
  }
}
