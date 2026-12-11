package org.checkerframework.checker.collectionownership;

import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.calledmethods.CalledMethodsTransfer;
import org.checkerframework.checker.collectionownership.CollectionOwnershipAnnotatedTypeFactory.CollectionOwnershipType;
import org.checkerframework.checker.collectionownership.qual.CreatesCollectionObligation;
import org.checkerframework.checker.mustcall.MustCallAnnotatedTypeFactory;
import org.checkerframework.checker.mustcall.MustCallChecker;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.resourceleak.ResourceLeakUtils;
import org.checkerframework.dataflow.analysis.ConditionalTransferResult;
import org.checkerframework.dataflow.analysis.RegularTransferResult;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.UnderlyingAST;
import org.checkerframework.dataflow.cfg.UnderlyingAST.CFGMethod;
import org.checkerframework.dataflow.cfg.UnderlyingAST.CFGStatement;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.ConditionalNotNode;
import org.checkerframework.dataflow.cfg.node.GreaterThanNode;
import org.checkerframework.dataflow.cfg.node.LessThanNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.ObjectCreationNode;
import org.checkerframework.dataflow.cfg.node.SuperNode;
import org.checkerframework.dataflow.cfg.node.ThisNode;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.util.NodeUtils;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFAbstractTransfer;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * Transfer function for the collection ownership type system.
 *
 * <p>This class implements the transfer rules for collection ownership. In particular, it handles
 * ownership transfer through assignments, method invocations, and object creation. It refines
 * collections to {@code @OwningCollectionWithoutObligation} when a disposal loop discharges the
 * required must-call obligations of the iterated elements.
 *
 * <p>This class also creates temporary variables for expressions so their collection ownership
 * types can be refined in the store and later queried by the consistency checker.
 */
public class CollectionOwnershipTransfer
    extends CFAbstractTransfer<CFValue, CollectionOwnershipStore, CollectionOwnershipTransfer> {

  /** The type factory. */
  private final CollectionOwnershipAnnotatedTypeFactory atypeFactory;

  /** The checker. */
  private final CollectionOwnershipChecker checker;

  /** The MustCall type factory to manage temporary variables. */
  private final MustCallAnnotatedTypeFactory mcAtf;

  /**
   * True if -AnoLightweightOwnership was passed on the command line, so that no parameter takes
   * ownership of its argument.
   */
  private final boolean noLightweightOwnership;

  /**
   * Create a CollectionOwnershipTransfer.
   *
   * @param analysis the analysis
   * @param checker the checker
   */
  public CollectionOwnershipTransfer(
      CollectionOwnershipAnalysis analysis, CollectionOwnershipChecker checker) {
    super(analysis);
    this.atypeFactory = (CollectionOwnershipAnnotatedTypeFactory) analysis.getTypeFactory();
    this.mcAtf = ResourceLeakUtils.getMustCallAnnotatedTypeFactory(checker);
    this.checker = checker;
    this.noLightweightOwnership = checker.hasOption(MustCallChecker.NO_LIGHTWEIGHT_OWNERSHIP);
  }

  /**
   * Returns the initial store, in which each owning collection field of {@code this} has a
   * collection ownership type and parameters are initialized to their declared qualifier type.
   *
   * <p>Initializer expressions and blocks start each owning collection field declared in the class
   * at {@code @OwningCollectionBottom} (not yet assigned), and each constructor starts from the
   * state the initializers leave ({@code @OwningCollectionBottom} if there are none). Inherited
   * owning collection fields start at {@code @OwningCollection}, since the superclass constructor
   * may already have given them an obligation. Other instance methods start with the declared type
   * of the class's own fields (see {@link CFAbstractTransfer#initialStore}).
   *
   * @param underlyingAST the AST of the CFG being analyzed: a method, a lambda, a field
   *     initializer, or an initializer block
   * @param parameters a list of local variable nodes representing formal parameters (if any)
   * @return the initial store for {@code underlyingAST}
   */
  @Override
  public CollectionOwnershipStore initialStore(
      UnderlyingAST underlyingAST, List<LocalVariableNode> parameters) {
    CollectionOwnershipStore store = super.initialStore(underlyingAST, parameters);
    ClassTree classTree;
    boolean ownFieldsMayBeUnassigned;
    if (underlyingAST instanceof CFGStatement initializer) {
      if (isStaticInitializer(initializer.getCode())) {
        return store;
      }
      // For initializer code, super.initialStore returns the store that the previous initializer
      // left, not a copy.
      store = analysis.createCopiedStore(store);
      classTree = initializer.getClassTree();
      ownFieldsMayBeUnassigned = true;
    } else if (underlyingAST instanceof CFGMethod method) {
      MethodTree methodTree = method.getMethod();
      if (methodTree.getModifiers().getFlags().contains(Modifier.STATIC)) {
        return store;
      }
      classTree = method.getClassTree();
      ownFieldsMayBeUnassigned = TreeUtils.isConstructor(methodTree);
    } else {
      // A lambda starts from the store of its enclosing code.
      return store;
    }

    TypeElement classElement = TreeUtils.elementFromDeclaration(classTree);
    if (classElement == null) {
      throw new BugInCF("Class " + classTree.getSimpleName() + " has no element");
    }
    ThisReference thisReference = new ThisReference(classElement.asType());
    for (VariableElement field :
        ElementUtils.getAllFieldsIn(classElement, atypeFactory.getElementUtils())) {
      if (ElementUtils.isStatic(field) || !atypeFactory.isOwningCollectionField(field)) {
        continue;
      }
      FieldAccess fieldAccess = new FieldAccess(thisReference, field);
      if (store.getValue(fieldAccess) != null) {
        continue;
      }
      if (!field.getEnclosingElement().equals(classElement)) {
        // Inherited fields start at @OwningCollection
        store.insertValue(
            fieldAccess,
            analysis.createSingleAnnotationValue(atypeFactory.OWNINGCOLLECTION, field.asType()));
      } else if (ownFieldsMayBeUnassigned) {
        // Fields declared in the class start at @OwningCollectionBottom
        store.insertValue(
            fieldAccess, analysis.createSingleAnnotationValue(atypeFactory.BOTTOM, field.asType()));
      }
    }
    return store;
  }

  /**
   * Returns true if the given initializer is a static field initializer or a static initializer
   * block.
   *
   * @param initializer a field declaration or an initializer block
   * @return true if {@code initializer} is static
   */
  private static boolean isStaticInitializer(Tree initializer) {
    if (initializer instanceof BlockTree block) {
      return block.isStatic();
    }
    return initializer instanceof VariableTree field
        && field.getModifiers().getFlags().contains(Modifier.STATIC);
  }

  @Override
  public TransferResult<CFValue, CollectionOwnershipStore> visitAssignment(
      AssignmentNode node, TransferInput<CFValue, CollectionOwnershipStore> in) {
    // The superclass transfer function updates the input store in place, so compute the rhs's type
    // before calling it.
    Node rhs = removeCastsAndGetTmpVarIfPresent(node.getExpression());
    CollectionOwnershipType rhsType = atypeFactory.getCoType(rhs, in.getRegularStore());

    // Transfer ownership from the rhs to the lhs.
    TransferResult<CFValue, CollectionOwnershipStore> res = super.visitAssignment(node, in);

    Node lhs = removeCastsAndGetTmpVarIfPresent(node.getTarget());
    JavaExpression lhsJE = JavaExpression.fromNode(lhs);

    // Ownership usually transfers from the rhs into the lhs.
    // Some assignments instead create a non-owning alias at the lhs:
    //   1. desugared enhanced-for array temporaries
    //   2. reads from owning collection fields
    //   3. assignments to a variable explicitly declared @NotOwningCollection
    // In those cases the rhs keeps its existing ownership information.
    if (rhsType != null) {
      switch (rhsType) {
        case OwningCollection, OwningCollectionWithoutObligation -> {
          JavaExpression rhsJE = JavaExpression.fromNode(rhs);
          if (lhsJE.equals(rhsJE)) {
            // A self-assignment, such as `list = list`, does not move ownership.
            break;
          }
          if (node.isDesugaredFromEnhancedArrayForLoop()
              || (node.getExpression().getTree() instanceof ExpressionTree rhsTree
                  && atypeFactory.isOwningCollectionField(rhsTree))) {
            replaceInStores(res, lhsJE, atypeFactory.NOTOWNINGCOLLECTION);
          } else {
            // Make the RHS @NotOwningCollection to reflect the ownership transfer, unless there is
            // a @NotOwningCollection annotation, in which case there is no transfer and the lhs
            // should be @NotOwningCollection
            replaceInStores(
                res,
                hasExplicitNotOwningCollectionDeclaration(node) ? lhsJE : rhsJE,
                atypeFactory.NOTOWNINGCOLLECTION);
          }
        }
        default -> {}
      }
    }
    return res;
  }

  /**
   * May refine the type of the collection to @OwningCollectionWithoutObligation in the else store
   * of the incoming transfer result. Does so if the given AST tree is the condition for a disposal
   * loop whose body definitely calls every must-call method on every element of the collection. If
   * the loop has several CFG copies (as in a {@code finally} block), which share the condition
   * tree, every copy must do so.
   *
   * @param res the incoming transfer result
   * @param tree the AST tree that may represent a disposal-loop condition
   * @return the resulting transfer result
   */
  private TransferResult<CFValue, CollectionOwnershipStore> updateStoreForDisposalLoop(
      TransferResult<CFValue, CollectionOwnershipStore> res, Tree tree) {
    List<DisposalLoopInfo> disposalLoopInfos =
        atypeFactory.getDisposalLoopInfosForConditionTree(tree);
    if (!disposalLoopInfos.isEmpty()) {
      CollectionOwnershipStore elseStore = res.getElseStore();
      // All the copies have the same collection expression.
      ExpressionTree collectionExpression = disposalLoopInfos.get(0).collectionExpression();
      // A loop over `(List<Resource>) list` disposes of the elements of `list`.
      ExpressionTree uncastCollectionExpression =
          TreeUtils.withoutParensOrCasts(collectionExpression);
      JavaExpression collectionJE = JavaExpression.fromTree(uncastCollectionExpression);

      // Read the collection's type at the loop condition, not before the collection expression:
      // for an iterator loop, the collection expression precedes the loop, and the loop body may
      // have transferred ownership of the collection.  If the store has no value for the
      // collection, as for an expression that the store cannot represent, use its type before the
      // loop.
      CFValue collectionValue =
          CFAbstractStore.canInsertJavaExpression(collectionJE)
              ? elseStore.getValue(collectionJE)
              : null;
      CollectionOwnershipType collectionCoType =
          collectionValue == null
              ? atypeFactory.getCoType(uncastCollectionExpression)
              : atypeFactory.getCoType(collectionValue.getAnnotations());
      if (collectionCoType == CollectionOwnershipType.OwningCollection) {
        List<String> requiredElementMethods =
            atypeFactory.getMustCallValuesOfElements(collectionExpression);
        if (requiredElementMethods != null
            && callsOnEveryElement(disposalLoopInfos, requiredElementMethods)) {
          elseStore.clearValue(collectionJE);
          elseStore.insertValue(collectionJE, atypeFactory.OWNINGCOLLECTIONWITHOUTOBLIGATION);
          return new ConditionalTransferResult<>(
              res.getResultValue(), res.getThenStore(), elseStore);
        }
      }
    }
    return res;
  }

  /**
   * Returns true if the body of each of the given loops definitely calls all of {@code methods} on
   * every iterated element.
   *
   * @param disposalLoopInfos disposal loops
   * @param methods the names of the methods to check
   * @return true if each loop body definitely calls all of {@code methods} on every element
   */
  private boolean callsOnEveryElement(
      List<DisposalLoopInfo> disposalLoopInfos, List<String> methods) {
    for (DisposalLoopInfo disposalLoopInfo : disposalLoopInfos) {
      if (!atypeFactory.callsOnEveryElement(disposalLoopInfo, methods)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns whether the target of the given assignment (which may be a variable declaration) is a
   * variable, or a component of an array variable, whose declared type is explicitly
   * {@code @NotOwningCollection}.
   *
   * <p>Such an assignment creates a non-owning alias at the lhs instead of consuming ownership from
   * the rhs expression.
   *
   * @param node an assignment node
   * @return true if the assignment's target is a variable or an array component with declared type
   *     {@code @NotOwningCollection}
   */
  private boolean hasExplicitNotOwningCollectionDeclaration(AssignmentNode node) {
    Tree targetTree =
        node.getTree() instanceof VariableTree variableTree
            ? variableTree
            : node.getTarget().getTree();
    if (targetTree == null) {
      return false;
    }
    // For an array access, such as `a[i][j]`, elementFromTree returns the array variable `a`, so
    // use the component type at the depth of the access.
    int arrayDepth = 0;
    while (targetTree instanceof ArrayAccessTree arrayAccess) {
      arrayDepth++;
      targetTree = TreeUtils.withoutParens(arrayAccess.getExpression());
    }
    if (!(TreeUtils.elementFromTree(targetTree) instanceof VariableElement declaredElement)) {
      return false;
    }
    TypeMirror declaredType = declaredElement.asType();
    for (int i = 0; i < arrayDepth; i++) {
      if (!(declaredType instanceof ArrayType arrayType)) {
        return false;
      }
      declaredType = arrayType.getComponentType();
    }
    return AnnotationUtils.containsSame(
        declaredType.getAnnotationMirrors(), atypeFactory.NOTOWNINGCOLLECTION);
  }

  @Override
  public TransferResult<CFValue, CollectionOwnershipStore> visitLessThan(
      LessThanNode node, TransferInput<CFValue, CollectionOwnershipStore> in) {
    TransferResult<CFValue, CollectionOwnershipStore> res = super.visitLessThan(node, in);
    return updateStoreForDisposalLoop(res, node.getTree());
  }

  @Override
  public TransferResult<CFValue, CollectionOwnershipStore> visitConditionalNot(
      ConditionalNotNode node, TransferInput<CFValue, CollectionOwnershipStore> in) {
    TransferResult<CFValue, CollectionOwnershipStore> res = super.visitConditionalNot(node, in);
    return updateStoreForDisposalLoop(res, node.getTree());
  }

  @Override
  public TransferResult<CFValue, CollectionOwnershipStore> visitGreaterThan(
      GreaterThanNode node, TransferInput<CFValue, CollectionOwnershipStore> in) {
    TransferResult<CFValue, CollectionOwnershipStore> res = super.visitGreaterThan(node, in);
    return updateStoreForDisposalLoop(res, node.getTree());
  }

  @Override
  public TransferResult<CFValue, CollectionOwnershipStore> visitMethodInvocation(
      MethodInvocationNode node, TransferInput<CFValue, CollectionOwnershipStore> in) {
    // The superclass transfer function updates the input store in place, so compute the types of
    // the receiver and the arguments before calling it.
    CollectionOwnershipStore storeBefore = in.getRegularStore();
    Node receiverNode = NodeUtils.removeCasts(node.getTarget().getReceiver());
    CollectionOwnershipType receiverType = atypeFactory.getCoType(receiverNode, storeBefore);
    List<Node> args = node.getArguments();
    List<@Nullable CollectionOwnershipType> argTypes = getCoTypes(args, storeBefore);
    List<JavaExpression> cmcfTargets = atypeFactory.getCreatesMustCallForTargets(node);
    List<JavaExpression> cmcfTargetsWithoutObligation = new ArrayList<>();
    for (JavaExpression target : cmcfTargets) {
      if (atypeFactory.getCoType(target, storeBefore)
          == CollectionOwnershipType.OwningCollectionWithoutObligation) {
        cmcfTargetsWithoutObligation.add(target);
      }
    }
    ExecutableElement method = node.getTarget().getMethod();
    boolean isMustCallMethod =
        ResourceLeakUtils.getRLCCalledMethodsAnnotatedTypeFactory(atypeFactory)
            .isMustCallMethod(method);
    CollectionOwnershipStore exceptionalStore = null;
    if (!cmcfTargets.isEmpty() || isMustCallMethod) {
      // The invoked method might have side effects before it throws an exception, so remove the
      // refinements that it might invalidate, as the superclass does for the regular store.
      exceptionalStore = storeBefore.copy();
      exceptionalStore.updateForMethodCall(node, null);
    }

    TransferResult<CFValue, CollectionOwnershipStore> res = super.visitMethodInvocation(node, in);

    updateStoreWithTempVar(res, node);

    MethodInvocationTree tree = node.getTree();
    res = transferOwnershipForMethodInvocation(method, tree, args, argTypes, res);
    if (tree != null) {
      // An invocation without a tree cannot be a disposal-loop condition.
      res = updateStoreForDisposalLoop(res, tree);
    }

    // Check whether the method is annotated @CreatesCollectionObligation.
    boolean hasCreatesCollectionObligation =
        atypeFactory.getDeclAnnotation(method, CreatesCollectionObligation.class) != null;
    if (hasCreatesCollectionObligation && !atypeFactory.insertsNull(node)) {
      JavaExpression receiverJE = JavaExpression.fromNode(receiverNode);
      if (receiverType == CollectionOwnershipType.OwningCollectionWithoutObligation) {
        replaceInStores(res, receiverJE, atypeFactory.OWNINGCOLLECTION);
      }
    }
    // A @CreatesMustCallFor method can insert into its targets, as a @CreatesCollectionObligation
    // method can insert into its receiver. It might also insert and then throw an exception, so
    // the targets are @OwningCollection on the exceptional edges too.  On normal return, a target
    // that the invocation passed to an owning parameter belongs to the callee, which is
    // responsible for anything that it inserted.
    for (JavaExpression target : cmcfTargetsWithoutObligation) {
      if (atypeFactory.getCoType(target, res.getRegularStore())
          != CollectionOwnershipType.NotOwningCollection) {
        replaceInStores(res, target, atypeFactory.OWNINGCOLLECTION);
      }
      if (exceptionalStore != null) {
        exceptionalStore.replaceValue(target, atypeFactory.OWNINGCOLLECTION);
      }
    }
    // A @CollectionFieldDestructor postcondition is a @PostconditionAnnotation, so the superclass
    // refines the destructed fields, viewpoint-adapted to the call site.
    // A `this(...)` call, or a call to a method with a `@CreatesMustCallFor` target that resolves
    // to `this` at the call site (such as `add(r)` with target "this", or a static `fill(this, r)`
    // with target "#1"), can insert into the owning collection fields, so assume that all of them
    // are @OwningCollection.  On normal return, however, a field that the method's
    // @CollectionFieldDestructor postcondition names for the receiver `this` keeps the
    // postcondition's refinement, because the method disposed of that field's elements.
    boolean isThisConstructorCall = tree != null && TreeUtils.isThisConstructorCall(tree);
    if (tree != null
        && ((isThisConstructorCall
                && (receiverNode instanceof ThisNode || receiverNode instanceof SuperNode))
            || atypeFactory.createsMustCallForThis(node))) {
      // Get the fields from the enclosing class rather than from the receiver's type. For
      // `super.m()`, the receiver's type is the superclass, but `m` can call an overriding method
      // that inserts into a field declared in this class.  Use the node's path rather than the
      // tree's:  a synthetic invocation, such as the `iterator()` call of `for (T t : this)`, has
      // no
      // path of its own.
      ClassTree classTree = TreePathUtil.enclosingClass(node.getTreePath());
      TypeElement classElement =
          classTree == null ? null : TreeUtils.elementFromDeclaration(classTree);
      assert classElement != null : "@AssumeAssertion(nullness): the call is inside a class";
      ThisReference thisReference = new ThisReference(classElement.asType());
      boolean receiverIsThis =
          receiverNode instanceof ThisNode || receiverNode instanceof SuperNode;
      for (VariableElement field :
          ElementUtils.getAllFieldsIn(classElement, atypeFactory.getElementUtils())) {
        if (ElementUtils.isStatic(field) || !atypeFactory.isOwningCollectionField(field)) {
          continue;
        }
        boolean destructedOnNormalReturn =
            receiverIsThis && atypeFactory.isCollectionFieldDestructorFor(method, field);
        if (!destructedOnNormalReturn) {
          replaceInStores(
              res, new FieldAccess(thisReference, field), atypeFactory.OWNINGCOLLECTION);
        }
        if (exceptionalStore != null) {
          exceptionalStore.replaceValue(
              new FieldAccess(thisReference, field), atypeFactory.OWNINGCOLLECTION);
        }
      }
    }
    if (exceptionalStore != null) {
      if (isMustCallMethod && tree != null) {
        // A destructor's postconditions also hold when it throws an exception.
        processPostconditions(node, exceptionalStore, method, tree);
      }
      res =
          res.withExceptionalStores(
              CalledMethodsTransfer.makeExceptionalStores(node, exceptionalStore));
    }
    return res;
  }

  /**
   * Returns the collection ownership type of each of the given arguments in the given store.
   *
   * @param args a method's or constructor's arguments
   * @param store the store in which to look up the types of the arguments
   * @return the collection ownership type of each element of {@code args} in {@code store}, with
   *     {@code null} for an argument whose type is not known
   */
  private List<@Nullable CollectionOwnershipType> getCoTypes(
      List<Node> args, CollectionOwnershipStore store) {
    List<@Nullable CollectionOwnershipType> result = new ArrayList<>(args.size());
    for (Node arg : args) {
      result.add(atypeFactory.getCoType(removeCastsAndGetTmpVarIfPresent(arg), store));
    }
    return result;
  }

  /**
   * Executes collection ownership transfer in method invocations. Owning arguments to an owning
   * parameter lose ownership, unless -AnoLightweightOwnership was passed on the command line.
   *
   * <p>If the same collection is passed to more than one owning parameter, this method reports an
   * error and does not transfer that collection's ownership, because a collection has only one
   * owner.
   *
   * <p>Ownership is not transferred from a variable that a later argument reassigns, as in {@code
   * take(x, (x = y).size())}: after the arguments are evaluated, the variable no longer refers to
   * the collection that the callee receives.
   *
   * @param method the method whose parameters are checked
   * @param invocationTree the method invocation or object creation tree, or null if none
   * @param args the list of method arguments
   * @param argTypes the collection ownership type of each element of {@code args} before the
   *     invocation, as computed by {@link #getCoTypes}
   * @param res the transfer result so far
   * @return the updated transfer result
   */
  private TransferResult<CFValue, CollectionOwnershipStore> transferOwnershipForMethodInvocation(
      ExecutableElement method,
      @Nullable Tree invocationTree,
      List<Node> args,
      List<@Nullable CollectionOwnershipType> argTypes,
      TransferResult<CFValue, CollectionOwnershipStore> res) {
    if (noLightweightOwnership) {
      // Never transfer ownership to parameters, as the Resource Leak Checker does not.
      return res;
    }
    List<? extends VariableElement> params = method.getParameters();

    // The arguments whose ownership would be transferred, and the number of owning parameters to
    // which each collection is passed.  Two arguments pass the same collection if they are the same
    // expression and no argument between them reassigns it:  in `take(x, (x = y).size(), x)`, the
    // first and third arguments pass different collections.  An argument that a later argument
    // reassigns is counted, so that `take(x, x, (x = y))` is rejected, but its ownership is not
    // transferred.
    List<@Nullable JavaExpression> transferredArgs = new ArrayList<>();
    List<Boolean> reassignedArgs = new ArrayList<>();
    // For each argument whose ownership would be transferred, the index of the first argument that
    // passes the same collection.
    List<Integer> firstArgs = new ArrayList<>();
    // Maps the index of the first argument that passes a collection to the number of owning
    // parameters that receive the collection.
    Map<Integer, Integer> transferCounts = new HashMap<>();
    for (int i = 0; i < Math.min(args.size(), params.size()); i++) {
      VariableElement param = params.get(i);
      Node arg = removeCastsAndGetTmpVarIfPresent(args.get(i));
      JavaExpression argJE = JavaExpression.fromNode(arg);
      CollectionOwnershipType argType = argTypes.get(i);
      CollectionOwnershipType paramType =
          atypeFactory.getCoType(atypeFactory.getAnnotatedType(param).getPrimaryAnnotations());
      transferredArgs.add(null);
      reassignedArgs.add(false);
      firstArgs.add(i);
      if (argType == null || paramType == null) {
        continue;
      }

      boolean transferOwnership = false;
      switch (paramType) {
        case OwningCollection -> {
          switch (argType) {
            case OwningCollection:
            case OwningCollectionWithoutObligation:
              transferOwnership = true;
              break;
            default:
          }
        }
        case OwningCollectionWithoutObligation -> {
          switch (argType) {
            case OwningCollectionWithoutObligation:
              transferOwnership = true;
              break;
            default:
          }
        }
        default -> {}
      }
      Tree argTree = args.get(i).getTree();
      if ((paramType == CollectionOwnershipType.OwningCollection || transferOwnership)
          && argTree instanceof ExpressionTree argExprTree
          && atypeFactory.isOwningCollectionField(argExprTree)) {
        // An owning collection field keeps its ownership, so it cannot be passed to an
        // @OwningCollection parameter, nor to an @OwningCollectionWithoutObligation parameter that
        // would take ownership of it.
        checker.reportError(
            argTree, "transfer.owningcollection.field.ownership", argTree.toString());
      } else if (transferOwnership) {
        transferredArgs.set(i, argJE);
        reassignedArgs.set(i, ResourceLeakUtils.isReassignedByLaterArgument(invocationTree, i));
        // Find the latest earlier argument with the same expression.  If no argument between it and
        // this one reassigns the expression, both pass the same collection.
        for (int k = i - 1; k >= 0; k--) {
          if (argJE.equals(transferredArgs.get(k))) {
            if (!ResourceLeakUtils.isReassignedByLaterArgument(invocationTree, k, i)) {
              firstArgs.set(i, firstArgs.get(k));
            }
            break;
          }
        }
        transferCounts.merge(firstArgs.get(i), 1, Integer::sum);
      }
    }

    // Transfer ownership of each argument that is passed to exactly one owning parameter.
    for (int i = 0; i < transferredArgs.size(); i++) {
      JavaExpression argJE = transferredArgs.get(i);
      if (argJE == null) {
        continue;
      }
      int count = transferCounts.getOrDefault(firstArgs.get(i), 0);
      if (count == 1) {
        if (!reassignedArgs.get(i)) {
          replaceInStores(res, argJE, atypeFactory.NOTOWNINGCOLLECTION);
        }
      } else if (count > 1) {
        // Report the error once, at the first occurrence of the argument.
        transferCounts.put(firstArgs.get(i), 0);
        Tree argTree = args.get(i).getTree();
        if (argTree != null) {
          checker.reportError(
              argTree, "transfer.owningcollection.multiple", argTree, method.getSimpleName());
        }
      }
    }
    return res;
  }

  @Override
  public TransferResult<CFValue, CollectionOwnershipStore> visitObjectCreation(
      ObjectCreationNode node, TransferInput<CFValue, CollectionOwnershipStore> input) {
    // The superclass transfer function updates the input store in place, so compute the types of
    // the arguments before calling it.
    List<Node> args = node.getArguments();
    List<@Nullable CollectionOwnershipType> argTypes = getCoTypes(args, input.getRegularStore());

    TransferResult<CFValue, CollectionOwnershipStore> result =
        super.visitObjectCreation(node, input);
    updateStoreWithTempVar(result, node);

    // For an anonymous class, use the superclass constructor, whose parameters correspond to the
    // arguments.  The anonymous class's constructor may have an extra enclosing-instance parameter.
    ExecutableElement constructor = TreeUtils.getSuperConstructor(node.getTree());
    result =
        transferOwnershipForMethodInvocation(constructor, node.getTree(), args, argTypes, result);

    // The return value defaulting logic cannot recognize that a diamond-constructed collection
    // is a resource collection, as it runs before the type variable is inferred:
    //   List<Socket> = new ArrayList<>();
    // Thus, the following checks object creation expressions again on whether they are
    // resource collections created with a diamond, and if they are @OwningCollectionBottom, they
    // are refined to @OwningCollectionWithoutObligation, like any new collection. Change the type
    // of both the temporary variable and the computed expression itself.
    CollectionOwnershipStore store = result.getRegularStore();
    CFValue resultValue = result.getResultValue();
    Node tempVarNode = removeCastsAndGetTmpVarIfPresent(node);
    JavaExpression tempVarJE = JavaExpression.fromNode(tempVarNode);

    CollectionOwnershipType resolvedType = atypeFactory.getCoType(tempVarNode, store);
    if (atypeFactory.isResourceCollection(node.getTree())) {
      if (TreeUtils.isDiamondTree(node.getTree())
          && resolvedType == CollectionOwnershipType.OwningCollectionBottom) {
        store.clearValue(tempVarJE);
        store.insertValue(tempVarJE, atypeFactory.OWNINGCOLLECTIONWITHOUTOBLIGATION);
        resultValue =
            analysis.createSingleAnnotationValue(
                atypeFactory.OWNINGCOLLECTIONWITHOUTOBLIGATION, node.getType());
      }
    }

    return new RegularTransferResult<CFValue, CollectionOwnershipStore>(resultValue, store);
  }

  /**
   * Updates the store to give the temp var for {@code node} the same type as {@code node}.
   *
   * @param node the node to be assigned to a temporary variable
   * @param result the transfer result containing the store to be modified
   */
  public void updateStoreWithTempVar(
      TransferResult<CFValue, CollectionOwnershipStore> result, Node node) {
    // Must-call obligations on primitives are not supported.
    if (!TypesUtils.isPrimitiveOrBoxed(node.getType())) {
      LocalVariableNode temp = mcAtf.getTempVar(node);
      if (temp != null) {
        JavaExpression localExp = JavaExpression.fromNode(temp);
        Tree tree = node.getTree();
        assert tree != null
            : "@AssumeAssertion(nullness): Must Call creates temp vars only for nodes with trees";
        AnnotationMirror anm =
            atypeFactory.getAnnotatedType(tree).getPrimaryAnnotationInHierarchy(atypeFactory.TOP);
        insertIntoStores(result, localExp, anm == null ? atypeFactory.TOP : anm);
      }
    }
  }

  /**
   * Inserts {@code newAnno} as the value into all stores (conditional or not) in the result for
   * node, clearing the previous value first.
   *
   * @param result the TransferResult holding the stores to modify
   * @param target the receiver whose value should be modified
   * @param newAnno the new value
   */
  protected static void replaceInStores(
      TransferResult<CFValue, CollectionOwnershipStore> result,
      JavaExpression target,
      AnnotationMirror newAnno) {
    if (result.containsTwoStores()) {
      result.getThenStore().clearValue(target);
      result.getElseStore().clearValue(target);
      result.getThenStore().insertValue(target, newAnno);
      result.getElseStore().insertValue(target, newAnno);
    } else {
      result.getRegularStore().clearValue(target);
      result.getRegularStore().insertValue(target, newAnno);
    }
  }

  /**
   * Returns the temporary variable for {@code node} with casts removed, if one exists, or else
   * {@code node} with casts removed.
   *
   * @param node a node
   * @return the temporary variable for {@code node} with casts removed, or {@code node} with casts
   *     removed
   */
  protected Node removeCastsAndGetTmpVarIfPresent(Node node) {
    node = NodeUtils.removeCasts(node);
    Node tempVarForNode =
        ResourceLeakUtils.getRLCCalledMethodsAnnotatedTypeFactory(atypeFactory)
            .getTempVarForNode(node);
    if (tempVarForNode != null) {
      return tempVarForNode;
    }
    return node;
  }
}
