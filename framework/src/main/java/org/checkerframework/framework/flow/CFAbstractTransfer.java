package org.checkerframework.framework.flow;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.tools.javac.code.Symbol.ClassSymbol;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import org.checkerframework.checker.interning.qual.InternedDistinct;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;
import org.checkerframework.common.aliasing.AliasingAnnotatedTypeFactory;
import org.checkerframework.common.aliasing.AliasingChecker;
import org.checkerframework.common.aliasing.qual.NonLeaked;
import org.checkerframework.common.wholeprograminference.WholeProgramInference;
import org.checkerframework.dataflow.analysis.ConditionalTransferResult;
import org.checkerframework.dataflow.analysis.ForwardTransferFunction;
import org.checkerframework.dataflow.analysis.RegularTransferResult;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.UnderlyingAST;
import org.checkerframework.dataflow.cfg.UnderlyingAST.CFGLambda;
import org.checkerframework.dataflow.cfg.UnderlyingAST.CFGMethod;
import org.checkerframework.dataflow.cfg.block.ExceptionBlock;
import org.checkerframework.dataflow.cfg.node.AbstractNodeVisitor;
import org.checkerframework.dataflow.cfg.node.AnyPatternNode;
import org.checkerframework.dataflow.cfg.node.ArrayAccessNode;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.BinaryOperationNode;
import org.checkerframework.dataflow.cfg.node.BitwiseAndNode;
import org.checkerframework.dataflow.cfg.node.BitwiseOrNode;
import org.checkerframework.dataflow.cfg.node.BitwiseXorNode;
import org.checkerframework.dataflow.cfg.node.BooleanLiteralNode;
import org.checkerframework.dataflow.cfg.node.CaseNode;
import org.checkerframework.dataflow.cfg.node.ClassNameNode;
import org.checkerframework.dataflow.cfg.node.ConditionalAndNode;
import org.checkerframework.dataflow.cfg.node.ConditionalNotNode;
import org.checkerframework.dataflow.cfg.node.ConditionalOrNode;
import org.checkerframework.dataflow.cfg.node.DeconstructorPatternNode;
import org.checkerframework.dataflow.cfg.node.EqualToNode;
import org.checkerframework.dataflow.cfg.node.ExpressionStatementNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.InstanceOfNode;
import org.checkerframework.dataflow.cfg.node.LambdaResultExpressionNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.MarkerNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.NarrowingConversionNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NotEqualNode;
import org.checkerframework.dataflow.cfg.node.ObjectCreationNode;
import org.checkerframework.dataflow.cfg.node.ReturnNode;
import org.checkerframework.dataflow.cfg.node.StringConversionNode;
import org.checkerframework.dataflow.cfg.node.SwitchExpressionNode;
import org.checkerframework.dataflow.cfg.node.TernaryExpressionNode;
import org.checkerframework.dataflow.cfg.node.ThisNode;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
import org.checkerframework.dataflow.cfg.node.ValueLiteralNode;
import org.checkerframework.dataflow.cfg.node.VariableDeclarationNode;
import org.checkerframework.dataflow.cfg.node.WideningConversionNode;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.util.NodeUtils;
import org.checkerframework.dataflow.util.PurityChecker;
import org.checkerframework.dataflow.util.PurityKind;
import org.checkerframework.framework.flow.CFAbstractAnalysis.FieldInitialValue;
import org.checkerframework.framework.source.DiagMessage;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.QualifierUpperBounds;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.Contract;
import org.checkerframework.framework.util.Contract.ConditionalPostcondition;
import org.checkerframework.framework.util.Contract.Postcondition;
import org.checkerframework.framework.util.Contract.Precondition;
import org.checkerframework.framework.util.ContractsFromMethod;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeKindUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * The default analysis transfer function for the Checker Framework. It propagates information
 * through assignments. It uses the {@link AnnotatedTypeFactory} to provide checker-specific logic
 * to combine types (e.g., what is the type of a string concatenation, given the types of the two
 * operands) and acts as an abstraction function (e.g., determine the annotations on literals).
 *
 * <p>Design note: CFAbstractTransfer and its subclasses are supposed to act as transfer functions.
 * But, since the AnnotatedTypeFactory already existed and performed checker-independent type
 * propagation, CFAbstractTransfer delegates work to it instead of duplicating some logic in
 * CFAbstractTransfer. The checker-specific subclasses of CFAbstractTransfer do implement transfer
 * function logic themselves.
 */
public abstract class CFAbstractTransfer<
        V extends CFAbstractValue<V>,
        S extends CFAbstractStore<V, S>,
        T extends CFAbstractTransfer<V, S, T>>
    extends AbstractNodeVisitor<TransferResult<V, S>, TransferInput<V, S>>
    implements ForwardTransferFunction<V, S> {

  /** The analysis used by this transfer function. */
  protected final CFAbstractAnalysis<V, S, T> analysis;

  /**
   * True if the analysis should use sequential Java semantics (i.e., assume that only one thread is
   * running at all times).
   */
  protected final boolean sequentialSemantics;

  /** True if whole-program inference is on. */
  private final boolean infer;

  /**
   * Maps each node of a guard that might have a side effect to the case nodes whose guards contain
   * it. (A guard can contain a switch whose guards contain the node.) Before the analysis analyzes
   * such a node, {@link #clearStaleSelectorValuesBefore} clears the values of the selector
   * expressions of those case nodes. {@link #visitCase} adds the entries; the analysis of a CFG
   * analyzes a case node before the nodes of its guard. The entries persist after the analysis, for
   * when the analysis reanalyzes a block of the CFG to compute the store at a tree.
   *
   * <p>The keys and the elements of the values are compared by identity, because distinct nodes can
   * be equal. The entries are for the compilation unit {@link #guardSideEffectNodesRoot}.
   */
  private final IdentityHashMap<Node, Set<CaseNode>> guardSideEffectNodeCases =
      new IdentityHashMap<>();

  /** The compilation unit for which {@link #guardSideEffectNodeCases} holds, or null. */
  private @Nullable CompilationUnitTree guardSideEffectNodesRoot;

  /**
   * Creates a CFAbstractTransfer.
   *
   * @param analysis the analysis used by this transfer function
   */
  protected CFAbstractTransfer(CFAbstractAnalysis<V, S, T> analysis) {
    this(analysis, false);
  }

  /**
   * Constructor that allows forcing concurrent semantics to be on for this instance of
   * CFAbstractTransfer.
   *
   * @param analysis the analysis used by this transfer function
   * @param forceConcurrentSemantics true if concurrent semantics should be forced to be on. If
   *     false, concurrent semantics are turned off by default, but the user can still turn them on
   *     via {@code -AconcurrentSemantics}. If true, the user cannot turn off concurrent semantics.
   */
  protected CFAbstractTransfer(
      CFAbstractAnalysis<V, S, T> analysis, boolean forceConcurrentSemantics) {
    this.analysis = analysis;
    this.sequentialSemantics =
        !(forceConcurrentSemantics || analysis.checker.hasOption("concurrentSemantics"));
    this.infer = analysis.checker.hasOption("infer");
  }

  /**
   * Returns true if the transfer function uses sequential semantics, false if it uses concurrent
   * semantics. Useful when creating an empty store, since a store makes different decisions
   * depending on whether sequential or concurrent semantics are used.
   *
   * @return true if the transfer function uses sequential semantics, false if it uses concurrent
   *     semantics
   */
  @Pure
  public boolean usesSequentialSemantics() {
    return sequentialSemantics;
  }

  /**
   * A hook for subclasses to modify the result of the transfer function. This method is called
   * before returning the abstract value {@code value} as the result of the transfer function.
   *
   * <p>If a subclass overrides this method, the subclass should also override {@link
   * #finishValue(CFAbstractValue,CFAbstractStore,CFAbstractStore)}.
   *
   * @param value a value to possibly modify
   * @param store the store
   * @return the possibly-modified value
   */
  @SideEffectFree
  protected @Nullable V finishValue(@Nullable V value, S store) {
    return value;
  }

  /**
   * A hook for subclasses to modify the result of the transfer function. This method is called
   * before returning the abstract value {@code value} as the result of the transfer function.
   *
   * <p>If a subclass overrides this method, the subclass should also override {@link
   * #finishValue(CFAbstractValue,CFAbstractStore)}.
   *
   * @param value the value to finish
   * @param thenStore the "then" store
   * @param elseStore the "else" store
   * @return the possibly-modified value
   */
  @SideEffectFree
  protected @Nullable V finishValue(@Nullable V value, S thenStore, S elseStore) {
    return value;
  }

  /**
   * Returns the abstract value of a non-leaf tree {@code tree}, as computed by the {@link
   * AnnotatedTypeFactory}.
   *
   * @return the abstract value of a non-leaf tree {@code tree}, as computed by the {@link
   *     AnnotatedTypeFactory}
   */
  protected V getValueFromFactory(Tree tree, Node node) {
    GenericAnnotatedTypeFactory<V, S, T, ? extends CFAbstractAnalysis<V, S, T>> factory =
        analysis.atypeFactory;
    Tree preTree = analysis.getCurrentTree();
    analysis.setCurrentTree(tree);
    AnnotatedTypeMirror at;
    try {
      if (node instanceof MethodInvocationNode min && min.getIterableExpression() != null) {
        ExpressionTree iter = min.getIterableExpression();
        at = factory.getIterableElementType(iter);
      } else if (node instanceof ArrayAccessNode aan && aan.getArrayExpression() != null) {
        ExpressionTree array = aan.getArrayExpression();
        at = factory.getIterableElementType(array);
      } else {
        at = factory.getAnnotatedType(tree);
      }
    } catch (Throwable t) {
      throw BugInCF.addLocation(tree, t);
    } finally {
      analysis.setCurrentTree(preTree);
    }
    return analysis.createAbstractValue(at);
  }

  /**
   * The fixed initial store which includes values from field initialization and, if analyzing a
   * lambda, final local variables.
   */
  private @Nullable S fixedInitialStore = null;

  /**
   * Sets a fixed initial store.
   *
   * @param s initial store; possibly null
   */
  public void setFixedInitialStore(@Nullable S s) {
    fixedInitialStore = s;
  }

  /** The initial store maps method formal parameters to their currently most refined type. */
  @Override
  public S initialStore(UnderlyingAST underlyingAST, List<LocalVariableNode> parameters) {
    if (underlyingAST.getKind() != UnderlyingAST.Kind.LAMBDA
        && underlyingAST.getKind() != UnderlyingAST.Kind.METHOD) {
      if (fixedInitialStore != null) {
        return fixedInitialStore;
      } else {
        return analysis.createEmptyStore(sequentialSemantics);
      }
    }

    S store;

    AnnotatedTypeFactory atypeFactory = analysis.getTypeFactory();

    if (underlyingAST.getKind() == UnderlyingAST.Kind.METHOD) {

      if (fixedInitialStore != null) {
        // copy knowledge
        store = analysis.createCopiedStore(fixedInitialStore);
        // The fixed initial store of a method of a local or anonymous class is the store where the
        // class is declared.  The code that declares a captured local variable, or the method
        // itself, might reassign a variable that the value of the captured variable names, before
        // the method runs, as when the method runs a second time.
        // The facts of the captured values were established in the class that encloses the
        // declaration of the method's class, or were inherited from the class that declares the
        // captured variable.
        CFGMethod capturingMethod = (CFGMethod) underlyingAST;
        ClassTree methodClass = capturingMethod.getClassTree();
        TreePath classPath = atypeFactory.getPath(methodClass);
        ClassTree captureClass =
            classPath == null ? null : TreePathUtil.enclosingClass(classPath.getParentPath());
        removeFactsNamingVariablesAssignedInScope(
            store,
            enclosingScopes(atypeFactory.getPath(capturingMethod.getMethod())),
            captureClass == null ? methodClass : captureClass);
      } else {
        store = analysis.createEmptyStore(sequentialSemantics);
      }

      for (LocalVariableNode p : parameters) {
        AnnotatedTypeMirror anno = atypeFactory.getAnnotatedType(p.getElement());
        store.initializeMethodParameter(p, analysis.createAbstractValue(anno));
      }

      AnnotatedTypeMirror implicitThis = atypeFactory.getSelfType(underlyingAST.getCode());
      if (implicitThis != null) {
        V thisSelf = analysis.createAbstractValue(implicitThis);
        store.thisValue = thisSelf.mostSpecific(store.thisValue, null);
      }

      // add properties known through precondition
      CFGMethod method = (CFGMethod) underlyingAST;
      MethodTree methodDeclTree = method.getMethod();
      ExecutableElement methodElem = TreeUtils.elementFromDeclaration(methodDeclTree);
      addInformationFromPreconditions(store, atypeFactory, method, methodDeclTree, methodElem);

      addInitialFieldValues(store, method.getClassTree(), methodDeclTree);

      // The method might run more than once, so an assignment in its body might precede a use.
      addFinalLocalValues(store, methodElem, enclosingScopes(atypeFactory.getPath(methodDeclTree)));

      if (shouldPerformWholeProgramInference(methodDeclTree, methodElem)) {
        Map<AnnotatedDeclaredType, ExecutableElement> overriddenMethods =
            AnnotatedTypes.overriddenMethods(
                atypeFactory.getElementUtils(), atypeFactory, methodElem);
        for (Map.Entry<AnnotatedDeclaredType, ExecutableElement> pair :
            overriddenMethods.entrySet()) {
          AnnotatedExecutableType overriddenMethod =
              AnnotatedTypes.asMemberOf(
                  atypeFactory.getProcessingEnv().getTypeUtils(),
                  atypeFactory,
                  pair.getKey(),
                  pair.getValue());

          // Infers parameter and receiver types of the method based
          // on the overridden method.
          atypeFactory
              .getWholeProgramInference()
              .updateFromOverride(methodDeclTree, methodElem, overriddenMethod);
        }
      }

    } else if (underlyingAST.getKind() == UnderlyingAST.Kind.LAMBDA) {
      CFGLambda lambda = (CFGLambda) underlyingAST;
      // The body of the lambda expression and the code that creates it.
      List<Tree> lambdaScopes = enclosingScopes(atypeFactory.getPath(lambda.getLambdaTree()));
      if (fixedInitialStore != null) {
        // Create a copy and keep only the field values (nothing else applies).
        store = analysis.createCopiedStore(fixedInitialStore);
        // Allow that local variables are retained; they are effectively final,
        // otherwise Java wouldn't allow access from within the lambda.
        // TODO: what about the other information? Can code further down be simplified?
        // store.localVariableValues.clear();
        store.classValues.clear();
        store.arrayValues.clear();
        // The code that declares a captured local variable, or the code that creates the lambda
        // expression, might reassign a variable that the value of the captured variable names,
        // after the lambda expression is created.  The lambda body might run after that
        // reassignment.
        // The facts of the captured values were established in the class that encloses the lambda
        // expression, or were inherited from the class that declares the captured variable.
        removeFactsNamingVariablesAssignedInScope(
            store, lambdaScopes, enclosingClass(lambda.getLambdaTree()));
        // If the lambda is leaked or the lambda is impure, remove any information about
        // modifiable method values from the initial store.
        TreePath lambdaBody = atypeFactory.getPath(lambda.getLambdaTree().getBody());
        if (doesLambdaLeak(lambda, atypeFactory)
            || !isExpressionOrStatementPure(lambdaBody, atypeFactory)) {
          store.methodCallExpressions.keySet().removeIf(MethodCall::isModifiableByOtherCode);
        }
      } else {
        store = analysis.createEmptyStore(sequentialSemantics);
      }

      for (LocalVariableNode p : parameters) {
        try {
          AnnotatedTypeMirror anno = atypeFactory.getAnnotatedType(p.getElement());
          store.initializeMethodParameter(p, analysis.createAbstractValue(anno));
        } catch (Exception e) {
          throw new BugInCF("Problem in parameter " + p + " of lambda " + lambda, e);
        }
      }

      @SuppressWarnings("interning:assignment") // used in == tests
      @InternedDistinct Tree enclosingTree =
          TreePathUtil.enclosingOfKind(
              atypeFactory.getPath(lambda.getLambdaTree()), TreeUtils.classAndMethodTreeKinds());

      Element enclosingElement = null;
      if (enclosingTree instanceof MethodTree enclosingMt) {
        // If it is in an initializer, we need to use locals from the initializer.
        enclosingElement = TreeUtils.elementFromDeclaration(enclosingMt);

      } else if (TreeUtils.isClassTree(enclosingTree)) {

        // Try to find an enclosing initializer block.
        // Would love to know if there was a better way.
        // Find any enclosing element of the lambda (using trees).
        // Then go up the elements to find an initializer element (which can't be found with
        // the tree).
        TreePath loopTree = atypeFactory.getPath(lambda.getLambdaTree()).getParentPath();
        Element anEnclosingElement = null;
        while (loopTree.getLeaf() != enclosingTree) {
          Element sym = TreeUtils.elementFromTree(loopTree.getLeaf());
          if (sym != null) {
            anEnclosingElement = sym;
            break;
          }
          loopTree = loopTree.getParentPath();
        }
        while (anEnclosingElement != null
            && !anEnclosingElement.equals(TreeUtils.elementFromTree(enclosingTree))) {
          if (anEnclosingElement.getKind() == ElementKind.INSTANCE_INIT
              || anEnclosingElement.getKind() == ElementKind.STATIC_INIT) {
            enclosingElement = anEnclosingElement;
            break;
          }
          anEnclosingElement = anEnclosingElement.getEnclosingElement();
        }
      }
      if (enclosingElement != null) {
        addFinalLocalValues(store, enclosingElement, lambdaScopes);
      }

      // We want the initialization stuff, but need to throw out any refinements.
      Map<FieldAccess, V> fieldValuesClone = new HashMap<>(store.fieldValues);
      for (Map.Entry<FieldAccess, V> fieldValue : fieldValuesClone.entrySet()) {
        AnnotatedTypeMirror declaredType =
            atypeFactory.getAnnotatedType(fieldValue.getKey().getField());
        V lubbedValue =
            analysis.createAbstractValue(declaredType).leastUpperBound(fieldValue.getValue());
        store.fieldValues.put(fieldValue.getKey(), lubbedValue);
      }
    } else {
      assert false : "Unexpected tree: " + underlyingAST;
      store = null;
    }

    return store;
  }

  /**
   * Returns true if a given lambda expression might be leaked outside the method in which it
   * appears.
   *
   * <p>Currently, a lambda is considered leaked unless it is an argument to a method whose
   * corresponding formal parameter is annotated as @{@link NonLeaked}. The @{@link NonLeaked}
   * annotation is trusted, not checked.
   *
   * <p>For example, given the following code:
   *
   * <pre>{@code
   * void operateOver(Container container) {
   *    container.forEach(item -> {...});
   * }
   *
   * class Container {
   *   void forEach(@NonLeaked Consumer<T>)
   * }
   * }</pre>
   *
   * The lambda passed to {@code Container.forEach} is not leaked, as the parameter is annotated
   * with @{@link NonLeaked}.
   *
   * @param lambda the lambda
   * @param aTypeFactory an annotated type factory
   * @return true if the lambda might be leaked
   */
  private boolean doesLambdaLeak(CFGLambda lambda, AnnotatedTypeFactory aTypeFactory) {
    LambdaExpressionTree lambdaTree = lambda.getLambdaTree();
    Tree lambdaParent = aTypeFactory.getPath(lambdaTree).getParentPath().getLeaf();
    if (lambdaParent instanceof MethodInvocationTree invok) {
      ExecutableElement methodElt = TreeUtils.elementFromUse(invok);
      AliasingAnnotatedTypeFactory aliasingAtf =
          analysis
              .atypeFactory
              .getChecker()
              .getTypeFactoryOfSubcheckerOrNull(AliasingChecker.class);
      if (aliasingAtf != null) {
        int indexOfLambdaActual = invok.getArguments().indexOf(lambdaTree);
        List<? extends VariableElement> formals = methodElt.getParameters();
        // In a varargs invocation, the lambda may be an element of the vararg array, in which
        // case its index among the arguments is beyond the last formal parameter.
        VariableElement lambdaFormal =
            formals.get(Math.min(indexOfLambdaActual, formals.size() - 1));
        return aliasingAtf.getAnnotatedType(lambdaFormal).getAnnotation(NonLeaked.class) == null;
      }
    }
    return true;
  }

  /**
   * Returns true if the given expression or statement is pure.
   *
   * @param expressionOrStatement an expression or statement
   * @param aTypeFactory an annotated type factory
   * @return true if the given expression or statement is pure
   */
  private boolean isExpressionOrStatementPure(
      TreePath expressionOrStatement, AnnotatedTypeFactory aTypeFactory) {
    // TODO: almost certainly should not have to do this here. It is not enough to check for the
    // existence of the assume SideEffectFree/Deterministic flags at this point. The checker is
    // queried for these options, but the parsing of the assumePure flag into these flags are
    // done at the visitor-level. As a result, it's possible for only the assumePure flag to
    // exist here, which entails assumeSideEffectFree and assumeDeterministic
    boolean isAssumeSideEffectFreeEnabled =
        aTypeFactory.getChecker().hasOption("assumeSideEffectFree")
            || aTypeFactory.getChecker().hasOption("assumePure");
    boolean isAssumeDeterministicEnabled =
        aTypeFactory.getChecker().hasOption("assumeDeterministic")
            || aTypeFactory.getChecker().hasOption("assumePure");
    if (isAssumeSideEffectFreeEnabled && isAssumeDeterministicEnabled) {
      // Under the side effect free and deterministic assumptions, we can conclude
      // That the expression or statement is pure.
      return true;
    }
    PurityChecker.PurityResult result =
        PurityChecker.checkPurity(
            expressionOrStatement,
            aTypeFactory,
            TreePathUtil.enclosingMethod(expressionOrStatement),
            aTypeFactory.getProcessingEnv(),
            isAssumeSideEffectFreeEnabled,
            isAssumeDeterministicEnabled,
            aTypeFactory.getChecker().hasOption("assumePureGetters"));
    return result.isPure(EnumSet.of(PurityKind.SIDE_EFFECT_FREE, PurityKind.DETERMINISTIC));
  }

  /**
   * Adds field values to the initial store before {@code methodTree}.
   *
   * <p>The initializer value is inserted into {@code store} if the field is final and the field
   * type is immutable, as defined by {@link AnnotatedTypeFactory#isImmutable(TypeMirror)}.
   *
   * <p>The declared value is inserted into {@code store} if:
   *
   * <ul>
   *   <li>{@code methodTree} is a constructor and the field has an initializer. (Use the
   *       declaration type rather than the initializer because an initialization block might have
   *       re-set it.)
   *   <li>{@code methodTree} is not a constructor and the receiver is fully initialized as
   *       determined by {@link #isNotFullyInitializedReceiver(MethodTree)}.
   * </ul>
   *
   * @param store initial store into which field values are inserted; it might not be empty
   * @param classTree the class that contains {@code methodTree}
   * @param methodTree the method or constructor tree
   */
  private void addInitialFieldValues(S store, ClassTree classTree, MethodTree methodTree) {
    boolean isConstructor = TreeUtils.isConstructor(methodTree);
    TypeElement classEle = TreeUtils.elementFromDeclaration(classTree);
    for (FieldInitialValue<V> fieldInitialValue : analysis.getFieldInitialValues()) {
      VariableElement varEle = fieldInitialValue.fieldDecl().getField();
      // TODO: should field visibility matter? An access from outside the class might observe
      // the declared type instead of a refined type. Issue a warning to alert users?
      if (fieldInitialValue.initializer() != null
          && ElementUtils.isFinal(varEle)
          && analysis.atypeFactory.isImmutable(ElementUtils.getType(varEle))) {
        store.insertValue(fieldInitialValue.fieldDecl(), fieldInitialValue.initializer());
      }

      // Maybe insert the declared type:
      if (!isConstructor) {
        // If it's not a constructor, use the declared type if the receiver of the method is
        // fully initialized.
        boolean isInitializedReceiver = !isNotFullyInitializedReceiver(methodTree);
        if (isInitializedReceiver && varEle.getEnclosingElement().equals(classEle)) {
          store.insertValue(fieldInitialValue.fieldDecl(), fieldInitialValue.declared());
        }
      } else {
        // If it is a constructor, then only use the declared type if the field has been
        // initialized.
        if (fieldInitialValue.initializer() != null
            && varEle.getEnclosingElement().equals(classEle)) {
          store.insertValue(fieldInitialValue.fieldDecl(), fieldInitialValue.declared());
        }
      }
    }
  }

  /**
   * Adds information about effectively final variables (from outer scopes).
   *
   * @param store the store to add to
   * @param enclosingElement the enclosing element of the code we are analyzing
   * @param useScopes the bodies of the code we are analyzing and of the code that encloses it (see
   *     {@link #enclosingScopes}); a fact that names a variable that one of them assigns is not
   *     added
   */
  private void addFinalLocalValues(S store, Element enclosingElement, List<Tree> useScopes) {
    // add information about effectively final variables (from outer scopes)
    for (Map.Entry<VariableElement, V> e : analysis.atypeFactory.getFinalLocalValues().entrySet()) {

      VariableElement elem = e.getKey();

      // TODO: There is a design flaw where the values of final local values leaks
      // into other methods of the same class. For example, in
      // class a { void b() {...} void c() {...} }
      // local values from b() would be visible in the store for c(),
      // even though they should only be visible in b() and in classes
      // defined inside the method body of b().
      // This is partly because GenericAnnotatedTypeFactory.performFlowAnalysis does not call
      // itself recursively to analyze inner classes, but instead pops classes off of a queue,
      // and the information about known final local values is stored by
      // GenericAnnotatedTypeFactory.analyze in GenericAnnotatedTypeFactory.flowResult, which
      // is visible to all classes in the queue regardless of their level of recursion.

      // We work around this here by ensuring that we only add a final local value to a
      // method's store if that method is enclosed by the method where the local variables
      // were declared.

      // Find the enclosing method of the element
      Element enclosingMethodOfVariableDeclaration = elem.getEnclosingElement();

      if (enclosingMethodOfVariableDeclaration != null) {

        // Now find all the enclosing methods of the code we are analyzing. If any one of
        // them matches the above, then the final local variable value applies.
        Element enclosingMethodOfCurrentMethod = enclosingElement;

        while (enclosingMethodOfCurrentMethod != null) {
          if (enclosingMethodOfVariableDeclaration.equals(enclosingMethodOfCurrentMethod)) {
            @Nullable V value =
                withoutFactsNamingVariablesAssignedInScope(e.getValue(), elem, useScopes, null);
            if (value != null) {
              LocalVariable l = new LocalVariable(elem);
              store.insertValue(l, value);
            }
            break;
          }

          enclosingMethodOfCurrentMethod = enclosingMethodOfCurrentMethod.getEnclosingElement();
        }
      }
    }
  }

  /**
   * Removes from the local variable values of {@code store} the facts that might name a variable
   * that is assigned in the code that declares the local variable or in one of {@code useScopes}
   * (see {@link #withoutFactsNamingVariablesAssignedInScope}). Removes the value of a local
   * variable if no informative value remains.
   *
   * @param store a store that holds the values of captured local variables
   * @param useScopes the bodies of the code that uses the values and of the code that encloses it
   *     (see {@link #enclosingScopes})
   * @param captureClass the class that encloses the code at which {@code store} captured the
   *     values, or null if it is not known (see {@link
   *     #withoutFactsNamingVariablesAssignedInScope})
   */
  private void removeFactsNamingVariablesAssignedInScope(
      S store, List<Tree> useScopes, @Nullable ClassTree captureClass) {
    Iterator<Map.Entry<LocalVariable, V>> localIterator =
        store.localVariableValues.entrySet().iterator();
    while (localIterator.hasNext()) {
      Map.Entry<LocalVariable, V> entry = localIterator.next();
      @Nullable V value =
          withoutFactsNamingVariablesAssignedInScope(
              entry.getValue(), entry.getKey().getElement(), useScopes, captureClass);
      if (value == null) {
        localIterator.remove();
      } else {
        entry.setValue(value);
      }
    }
  }

  /**
   * A variable that an assignment assigns, and the location of the assignment.
   *
   * @param variable the variable that the assignment assigns
   * @param path the path to the assignment, or null if it is not known
   */
  private record AssignedVariable(VariableElement variable, @Nullable TreePath path) {}

  /**
   * Caches the result of {@link #variablesAssignedInScope}, by the tree that was scanned. Two trees
   * are the same only if they are the same object. It holds only trees of {@link
   * #variablesAssignedInCacheRoot}.
   */
  private final IdentityHashMap<Tree, List<AssignedVariable>> variablesAssignedInCache =
      new IdentityHashMap<>();

  /**
   * The compilation unit whose trees {@link #variablesAssignedInCache} holds, or null if it holds
   * none.
   */
  private @Nullable CompilationUnitTree variablesAssignedInCacheRoot = null;

  /**
   * Returns {@code value}, a value of the effectively final local variable {@code variable}, such
   * as its value when it was initialized or when a lambda expression was created, without the facts
   * that might name a local variable or field that the code in which {@code variable} is declared,
   * or code that encloses it, assigns (see {@link #declaringScopes} and {@link
   * #variablesAssignedInScope}). Returns null if no informative value remains (see {@link
   * #valueNotNaming} and {@link #isInformative}).
   *
   * <p>The value is used within a lambda expression or a class that is declared in that code. When
   * the lambda expression or a method of the class runs, the code might have reassigned a variable
   * that the value names, either before or after the lambda expression or the class was created.
   * For example, in
   *
   * <pre>{@code
   * final int j = i;
   * this.a = new int[0];
   * Runnable r = () -> { this.a[j] = 1; };
   * }</pre>
   *
   * where {@code i} is less than the length of the old {@code this.a}, {@code j} is not less than
   * the length of the new one.
   *
   * <p>The facts of {@code value} are written where {@code variable} is declared. Code that
   * encloses the class in which {@code variable} is declared has a different {@code this}, so the
   * facts cannot be parsed there. For example, a fact "this.f" about {@code L.this.f}, where {@code
   * L} is a local class, would parse as an access of a different field {@code f} of the enclosing
   * class. So, for an assignment in such code, only the text of the facts is examined (see {@link
   * DependentTypesHelper#mightName(String, VariableElement, TreePath)}).
   *
   * <p>A value that a lambda expression captures might also contain facts that were established in
   * the class that encloses the lambda expression ({@code captureClass}), such as a fact "this.h.f"
   * about the field {@code h} of a local class, where the class that declares {@code variable} has
   * a different field {@code h}. The value does not record which facts were established where, so
   * the facts are parsed only in code whose class is both the class that declares {@code variable}
   * and {@code captureClass}; elsewhere, only the text of the facts is examined.
   *
   * <p>The code that uses the value might not be within any of those scopes, and it, or the code
   * that encloses it, might also assign such a variable. For example, a method of a local class
   * that is declared where {@code variable} is might create a lambda expression that uses {@code
   * variable}, assign a field that the value names, and then invoke the lambda expression. The
   * assignments in {@code useScopes} are examined as well.
   *
   * @param value the value of {@code variable} when it was initialized
   * @param variable an effectively final local variable
   * @param useScopes the bodies of the code that uses the value and of the code that encloses it
   *     (see {@link #enclosingScopes})
   * @param captureClass the class that encloses the lambda expression that captured {@code value},
   *     or null if {@code value} is the value of {@code variable} when it was initialized
   * @return {@code value} without the facts that might name a variable that the code in which
   *     {@code variable} is declared, or code that encloses it, assigns, or that one of {@code
   *     useScopes} assigns, or null if no informative value remains
   */
  private @Nullable V withoutFactsNamingVariablesAssignedInScope(
      V value, VariableElement variable, List<Tree> useScopes, @Nullable ClassTree captureClass) {
    if (!analysis.getTypeFactory().getDependentTypesHelper().hasDependentAnnotations()) {
      return value;
    }
    ClassTree declaringClass =
        enclosingClass(analysis.getTypeFactory().declarationFromElement(variable));
    @SuppressWarnings("interning:not.interned") // reference equality of class trees
    boolean factsHaveOneClass = captureClass == null || captureClass == declaringClass;
    // A scope is examined once, even if it both declares `variable` and contains the use.
    List<Tree> scopes = new ArrayList<>(declaringScopes(variable));
    for (Tree useScope : useScopes) {
      @SuppressWarnings("interning:not.interned") // reference equality of trees
      boolean known = scopes.stream().anyMatch(s -> s == useScope);
      if (!known) {
        scopes.add(useScope);
      }
    }
    V result = value;
    for (Tree scope : scopes) {
      List<AssignedVariable> assigned = variablesAssignedInScope(scope);
      @SuppressWarnings("interning:not.interned") // reference equality of class trees
      boolean sameClass =
          factsHaveOneClass && declaringClass != null && enclosingClass(scope) == declaringClass;
      if (!sameClass) {
        List<AssignedVariable> textOnly = new ArrayList<>(assigned.size());
        for (AssignedVariable a : assigned) {
          textOnly.add(new AssignedVariable(a.variable(), null));
        }
        assigned = textOnly;
      }
      result = withoutFactsNaming(result, assigned);
      if (result == null) {
        return null;
      }
    }
    return result;
  }

  /**
   * Returns the innermost class that encloses {@code tree}, or null if it is not known.
   *
   * @param tree a tree, or null
   * @return the innermost class that encloses {@code tree}, or null if it is not known
   */
  private @Nullable ClassTree enclosingClass(@Nullable Tree tree) {
    if (tree == null) {
      return null;
    }
    TreePath path = analysis.getTypeFactory().getPath(tree);
    return path == null ? null : TreePathUtil.enclosingClass(path);
  }

  /**
   * Returns {@code value} without the facts that might name one of {@code variables}, or null if no
   * informative value remains (see {@link #valueNotNaming} and {@link #isInformative}).
   *
   * @param value an abstract value
   * @param variables variables that are assigned, and the locations of the assignments
   * @return {@code value} without the facts that might name one of {@code variables}, or null if no
   *     informative value remains
   */
  private @Nullable V withoutFactsNaming(V value, List<AssignedVariable> variables) {
    V result = value;
    for (AssignedVariable assigned : variables) {
      if (result.mightName(assigned.variable(), assigned.path())) {
        result = informativeValueNotNaming(result, assigned.variable(), assigned.path());
        if (result == null) {
          return null;
        }
      }
    }
    return result;
  }

  /**
   * Returns the body of the method, lambda expression, or initializer in which the local variable
   * {@code variable} is declared, followed by the bodies of the methods, lambda expressions, and
   * initializers that enclose it, innermost first. Returns an empty list if they cannot be
   * determined.
   *
   * <p>The enclosing code, not only the code in which {@code variable} is declared, might assign a
   * variable before a lambda expression that captures {@code variable} runs. For example, a method
   * might invoke a lambda expression that declares {@code variable} and creates an inner lambda
   * expression that captures it, then assign a field, then invoke the inner lambda expression.
   *
   * @param variable a local variable
   * @return the bodies of the code in which {@code variable} is declared and of the code that
   *     encloses it, innermost first
   */
  private List<Tree> declaringScopes(VariableElement variable) {
    GenericAnnotatedTypeFactory<V, S, T, ? extends CFAbstractAnalysis<V, S, T>> factory =
        analysis.getTypeFactory();
    Tree declaration = factory.declarationFromElement(variable);
    if (declaration == null) {
      return Collections.emptyList();
    }
    return enclosingScopes(factory.getPath(declaration));
  }

  /**
   * Returns the bodies of the methods, lambda expressions, and initializers that enclose {@code
   * path}, innermost first. If {@code path} is a method or a lambda expression, its body is first.
   *
   * @param path a location, or null
   * @return the bodies of the code that encloses {@code path}, innermost first; empty if {@code
   *     path} is null
   */
  private List<Tree> enclosingScopes(@Nullable TreePath path) {
    List<Tree> result = new ArrayList<>();
    while (path != null) {
      Tree leaf = path.getLeaf();
      TreePath parent = path.getParentPath();
      if (leaf instanceof MethodTree methodTree) {
        if (methodTree.getBody() != null) {
          result.add(methodTree.getBody());
        }
      } else if (leaf instanceof LambdaExpressionTree lambdaTree) {
        result.add(lambdaTree.getBody());
      } else if (parent != null
          && parent.getLeaf() instanceof ClassTree
          && !(leaf instanceof ClassTree)) {
        // `leaf` is a member of a class, such as an initializer block.
        result.add(leaf);
      }
      path = parent;
    }
    return result;
  }

  /**
   * Returns the local variables and fields that evaluating {@code scope}, or a lambda expression
   * within it, assigns (see {@link
   * DependentTypesHelper#assignsVariableThat(java.util.function.BiPredicate, Tree, boolean)}). A
   * lambda expression within {@code scope} might run at any time while the code of {@code scope}
   * runs, or afterward.
   *
   * @param scope the body of a method, lambda expression, or initializer
   * @return the local variables and fields that evaluating {@code scope}, or a lambda expression
   *     within it, assigns
   */
  private List<AssignedVariable> variablesAssignedInScope(Tree scope) {
    TreePath scopePath = analysis.getTypeFactory().getPath(scope);
    CompilationUnitTree root = scopePath == null ? null : scopePath.getCompilationUnit();
    @SuppressWarnings("interning:not.interned") // reference equality of compilation units
    boolean sameRoot = root == variablesAssignedInCacheRoot;
    if (!sameRoot) {
      // The cache holds trees of another compilation unit, which this transfer function has
      // finished.
      variablesAssignedInCache.clear();
      variablesAssignedInCacheRoot = root;
    }
    List<AssignedVariable> cached = variablesAssignedInCache.get(scope);
    if (cached != null) {
      return cached;
    }
    List<AssignedVariable> result = new ArrayList<>();
    analysis
        .getTypeFactory()
        .getDependentTypesHelper()
        .assignsVariableThat(
            (variable, path) -> {
              result.add(new AssignedVariable(variable, path));
              return false;
            },
            scope,
            true);
    variablesAssignedInCache.put(scope, result);
    return result;
  }

  /**
   * Returns the local variables and fields that evaluating one of {@code nodes} assigns (see {@link
   * DependentTypesHelper#assignsVariableThat(java.util.function.BiPredicate, Node...)}).
   *
   * @param nodes nodes, possibly assignment nodes
   * @return the local variables and fields that evaluating one of {@code nodes} assigns
   */
  private List<AssignedVariable> variablesAssignedIn(Node... nodes) {
    List<AssignedVariable> result = new ArrayList<>();
    analysis
        .getTypeFactory()
        .getDependentTypesHelper()
        .assignsVariableThat(
            (variable, path) -> {
              result.add(new AssignedVariable(variable, path));
              return false;
            },
            nodes);
    return result;
  }

  /**
   * Returns true if the receiver of a method or constructor might not yet be fully initialized.
   *
   * @param methodDeclTree the declaration of the method or constructor
   * @return true if the receiver of a method or constructor might not yet be fully initialized
   */
  @Pure
  protected boolean isNotFullyInitializedReceiver(MethodTree methodDeclTree) {
    return TreeUtils.isConstructor(methodDeclTree);
  }

  /**
   * Adds the information from all the preconditions of a method to the initial store in the method
   * body.
   *
   * @param initialStore the initial store for the method body
   * @param factory the type factory
   * @param methodAst the AST for a method declaration
   * @param methodDeclTree the declaration of the method; is a field of {@code methodAst}
   * @param methodElement the element for the method
   */
  protected void addInformationFromPreconditions(
      S initialStore,
      AnnotatedTypeFactory factory,
      CFGMethod methodAst,
      MethodTree methodDeclTree,
      ExecutableElement methodElement) {
    ContractsFromMethod contractsUtils = analysis.atypeFactory.getContractsFromMethod();
    Set<Precondition> preconditions = contractsUtils.getPreconditions(methodElement);
    StringToJavaExpression stringToJavaExpr =
        stringExpr ->
            StringToJavaExpression.atMethodBody(stringExpr, methodDeclTree, analysis.checker);
    for (Precondition p : preconditions) {
      String stringExpr = p.expressionString;
      AnnotationMirror annotation =
          p.viewpointAdaptDependentTypeAnnotation(
              analysis.atypeFactory, stringToJavaExpr, /* errorTree= */ null);
      JavaExpression exprJe;
      try {
        // TODO: currently, these expressions are parsed at the declaration (i.e. here) and
        // for every use. this could be optimized to store the result the first time.
        // (same for other annotations)
        exprJe = StringToJavaExpression.atMethodBody(stringExpr, methodDeclTree, analysis.checker);
      } catch (JavaExpressionParseException e) {
        // Errors are reported by BaseTypeVisitor.checkContractsAtMethodDeclaration().
        continue;
      }
      initialStore.insertValuePermitNondeterministic(exprJe, annotation);
    }
  }

  /**
   * The default visitor returns the input information unchanged, or in the case of conditional
   * input information, merged.
   */
  @Override
  public TransferResult<V, S> visitNode(Node n, TransferInput<V, S> in) {
    return createTransferResult(getValueFromFactory(n), in);
  }

  /**
   * Returns the abstract value of the given node according to the type factory, or null if the node
   * has no tree or its tree cannot have a type annotation.
   *
   * @param n a node
   * @return the abstract value of the node according to the type factory, or null
   */
  private @Nullable V getValueFromFactory(Node n) {
    // TODO: Handle implicit/explicit this and go to correct factory method.
    Tree tree = n.getTree();
    if (tree != null && TreeUtils.canHaveTypeAnnotation(tree)) {
      return getValueFromFactory(tree, n);
    }
    return null;
  }

  /**
   * Creates a TransferResult with the given value and the stores of the given input, merging the
   * input's then-store and else-store if it has them.
   *
   * <p>If the input has a regular store, the result has that store. If the input has a then-store
   * and an else-store, the result also has a then-store and an else-store, but each is the least
   * upper bound of the input's two stores. The result's then-store and else-store are distinct
   * objects, so a caller can refine either one in place.
   *
   * <p>There are two situations when creating a transfer result, depending on what the then-store
   * and else-store of the input describe:
   *
   * <ul>
   *   <li>The input stores describe a node evaluated earlier, such as an operand. The facts in
   *       their then-store and else-store need not be true when this node is true or false,
   *       respectively. For example, the then-store of {@code isNonNull(x)} does not hold when
   *       {@code Boolean.logicalXor(true, isNonNull(x))} is true. In that case, use this method,
   *       which merges the input stores.
   *   <li>The input stores describe this node, as for a cast, or this node passes them along
   *       unchanged for a later node to use, as for a boolean literal that is the right operand of
   *       {@code ==}. In that case, use {@link #createTransferResultKeepingStores}, which keeps the
   *       input stores.
   * </ul>
   *
   * @param value the abstract value of the result; possibly null
   * @param in the transfer input
   * @return a TransferResult with the given value, as modified by {@link #finishValue}, and the
   *     merged stores of {@code in}
   */
  @SideEffectFree
  protected TransferResult<V, S> createTransferResult(@Nullable V value, TransferInput<V, S> in) {
    if (in.containsTwoStores()) {
      // This computes the least upper bound even when the two stores are equal, because the
      // `equals` method of some stores ignores some facts. For example, InitializationStore ignores
      // the values of invariant fields.
      S thenStore = in.getThenStore().leastUpperBound(in.getElseStore());
      S elseStore = thenStore.copy();
      return new ConditionalTransferResult<>(
          finishValue(value, thenStore, elseStore), thenStore, elseStore);
    } else {
      S store = in.getRegularStore();
      return new RegularTransferResult<>(finishValue(value, store), store);
    }
  }

  /**
   * Creates a TransferResult with the given value and the stores of the given input, keeping the
   * input's then-store and else-store if it has them.
   *
   * <p>For example, the input of {@code a && b} merges the stores of the short-circuit edge from
   * {@code a} and the stores of {@code b}, so its then-store and else-store describe {@code a &&
   * b}.
   *
   * <p>Use this method when the input's then-store and else-store describe the current node, or
   * when the current node passes them along unchanged for a later node to use. Otherwise, use
   * {@link #createTransferResult(CFAbstractValue, TransferInput)}, which explains the difference.
   *
   * @param value the abstract value of the result; possibly null
   * @param in the transfer input
   * @return a TransferResult with the given value, as modified by {@link #finishValue}, and the
   *     stores of {@code in}
   */
  @SideEffectFree
  protected TransferResult<V, S> createTransferResultKeepingStores(
      @Nullable V value, TransferInput<V, S> in) {
    if (in.containsTwoStores()) {
      S thenStore = in.getThenStore();
      S elseStore = in.getElseStore();
      return new ConditionalTransferResult<>(
          finishValue(value, thenStore, elseStore), thenStore, elseStore);
    } else {
      S store = in.getRegularStore();
      return new RegularTransferResult<>(finishValue(value, store), store);
    }
  }

  /**
   * Creates a TransferResult whose value has the given annotation and type, and whose stores are
   * those of the given input, merged as by {@link #createTransferResult(CFAbstractValue,
   * TransferInput)}.
   *
   * @param anno the annotation for the result value
   * @param tm the type for the result value
   * @param in the transfer input
   * @return a TransferResult with a value built from {@code anno} and {@code tm}, as modified by
   *     {@link #finishValue}, and the merged stores of {@code in}
   */
  @SideEffectFree
  protected TransferResult<V, S> createTransferResult(
      AnnotationMirror anno, TypeMirror tm, TransferInput<V, S> in) {
    return createTransferResult(analysis.createSingleAnnotationValue(anno, tm), in);
  }

  /**
   * Creates a TransferResult just like the given one, but with the given value.
   *
   * <p>This default implementation returns the input information unchanged.
   *
   * @param value the value; possibly null
   * @param in the TransferResult to copy
   * @return the copied and modified TransferResult
   */
  @SideEffectFree
  protected TransferResult<V, S> recreateTransferResult(
      @Nullable V value, TransferResult<V, S> in) {
    if (in.containsTwoStores()) {
      S thenStore = in.getThenStore();
      S elseStore = in.getElseStore();
      return new ConditionalTransferResult<>(
          finishValue(value, thenStore, elseStore),
          thenStore,
          elseStore,
          in.getExceptionalStores());
    } else {
      S store = in.getRegularStore();
      return new RegularTransferResult<>(
          finishValue(value, store), store, in.getExceptionalStores());
    }
  }

  /**
   * Creates a TransferResult just like the given one, but with the given annotation as its value.
   *
   * <p>This default implementation returns the input information unchanged.
   *
   * @param anno the annotation
   * @param in the TransferResult to copy
   * @return the copied and modified TransferResult
   */
  @SideEffectFree
  protected TransferResult<V, S> recreateTransferResult(
      AnnotationMirror anno, TransferResult<V, S> in) {
    return recreateTransferResult(
        analysis.createSingleAnnotationValue(anno, in.getResultValue().getUnderlyingType()), in);
  }

  /**
   * Returns a TransferResult whose value is the literal's value according to the type factory.
   *
   * <p>If {@code n} is a boolean literal that is the right operand of {@code ==}, {@code !=},
   * {@code &}, {@code |}, or {@code ^} (possibly within parentheses, {@code !} operators, and
   * casts), the result's then-store and else-store are the then-store and else-store of {@code in}.
   * These describe the operator's left operand, and {@link #createTransferResultOfBooleanOperator}
   * uses them to compute the operator's then-store and else-store. Otherwise, the result's stores
   * are those of {@code in}, merged as by {@link #createTransferResult(CFAbstractValue,
   * TransferInput)}.
   */
  @Override
  public TransferResult<V, S> visitValueLiteral(ValueLiteralNode n, TransferInput<V, S> in) {
    if (n instanceof BooleanLiteralNode
        && in.containsTwoStores()
        && isRightOperandOfBooleanOperator(n.getTree())) {
      return createTransferResultKeepingStores(getValueFromFactory(n), in);
    }
    return super.visitValueLiteral(n, in);
  }

  /**
   * Returns true if the given tree is the right operand of {@code ==}, {@code !=}, {@code &},
   * {@code |}, or {@code ^}, possibly within parentheses, {@code !} operators, and casts.
   *
   * @param tree a tree
   * @return true if the tree is the right operand of a boolean operator
   */
  private boolean isRightOperandOfBooleanOperator(Tree tree) {
    TreePath path = analysis.atypeFactory.getPath(tree);
    if (path == null) {
      return false;
    }
    Tree operand = tree;
    for (TreePath parentPath = path.getParentPath();
        parentPath != null;
        parentPath = parentPath.getParentPath()) {
      Tree parent = parentPath.getLeaf();
      switch (parent.getKind()) {
        case PARENTHESIZED, TYPE_CAST, LOGICAL_COMPLEMENT -> operand = parent;
        case EQUAL_TO, NOT_EQUAL_TO, AND, OR, XOR -> {
          @SuppressWarnings("interning:not.interned") // reference equality of trees
          boolean isRightOperand = ((BinaryTree) parent).getRightOperand() == operand;
          return isRightOperand;
        }
        default -> {
          return false;
        }
      }
    }
    return false;
  }

  @Override
  public TransferResult<V, S> visitClassName(ClassNameNode n, TransferInput<V, S> in) {
    // The tree underlying a class name is a type tree.
    V value = null;

    Tree tree = n.getTree();
    if (tree != null) {
      if (TreeUtils.canHaveTypeAnnotation(tree)) {
        GenericAnnotatedTypeFactory<V, S, T, ? extends CFAbstractAnalysis<V, S, T>> factory =
            analysis.atypeFactory;
        analysis.setCurrentTree(tree);
        AnnotatedTypeMirror at = factory.getAnnotatedTypeFromTypeTree(tree);
        analysis.setCurrentTree(null);
        value = analysis.createAbstractValue(at);
      }
    }

    return createTransferResult(value, in);
  }

  @Override
  public TransferResult<V, S> visitFieldAccess(FieldAccessNode n, TransferInput<V, S> p) {
    S store = p.getRegularStore();
    V storeValue = store.getValue(n);
    // look up value in factory, and take the more specific one
    // TODO: handle cases, where this is not allowed (e.g. constructors in non-null type
    // systems)
    V factoryValue = getValueFromFactory(n.getTree(), n);
    V value = moreSpecificValue(factoryValue, storeValue);
    return new RegularTransferResult<>(finishValue(value, store), store);
  }

  @Override
  public TransferResult<V, S> visitArrayAccess(ArrayAccessNode n, TransferInput<V, S> p) {
    S store = p.getRegularStore();
    V storeValue = store.getValue(n);
    // look up value in factory, and take the more specific one
    V factoryValue = getValueFromFactory(n.getTree(), n);
    V value = moreSpecificValue(factoryValue, storeValue);
    return new RegularTransferResult<>(finishValue(value, store), store);
  }

  /** Uses the most specific type information available according to the store. */
  @Override
  public TransferResult<V, S> visitLocalVariable(LocalVariableNode n, TransferInput<V, S> in) {
    S store = in.getRegularStore();
    V valueFromStore = store.getValue(n);
    V valueFromFactory = getValueFromFactory(n.getTree(), n);
    V value = moreSpecificValue(valueFromFactory, valueFromStore);
    return new RegularTransferResult<>(finishValue(value, store), store);
  }

  @Override
  public TransferResult<V, S> visitThis(ThisNode n, TransferInput<V, S> in) {
    S store = in.getRegularStore();
    V valueFromStore = store.getValue(n);

    V valueFromFactory = null;
    V value = null;
    Tree tree = n.getTree();
    if (tree != null && TreeUtils.canHaveTypeAnnotation(tree)) {
      valueFromFactory = getValueFromFactory(tree, n);
    }

    if (valueFromFactory == null) {
      value = valueFromStore;
    } else {
      value = moreSpecificValue(valueFromFactory, valueFromStore);
    }

    return new RegularTransferResult<>(finishValue(value, store), store);
  }

  @Override
  public TransferResult<V, S> visitTernaryExpression(
      TernaryExpressionNode n, TransferInput<V, S> p) {
    // Each branch ends by assigning the value of the expression, and the input merges the stores
    // at the ends of the branches. So, the input's then-store and else-store describe this node.
    S thenStore = p.getThenStore();
    S elseStore = p.getElseStore();

    V thenValue = p.getValueOfSubNode(n.getThenOperand());
    V elseValue = p.getValueOfSubNode(n.getElseOperand());
    V resultValue = null;
    if (thenValue != null && elseValue != null) {
      // If a conditional expression is a poly expression, then its Java type is the type of
      // its context. (For example, the type of the conditional expression in `Object o = b
      // ? "" :  "";` is `Object`, not `String`.)  So, use the Java type of the conditional
      // expression and the annotations for each branch.
      TypeMirror conditionalType = TreeUtils.typeOf(n.getTree());
      // The resulting abstract value is the merge of the 'then' and 'else' branch.
      resultValue = thenValue.leastUpperBound(elseValue, conditionalType);
    }
    V finishedValue = finishValue(resultValue, thenStore, elseStore);
    return new ConditionalTransferResult<>(finishedValue, thenStore, elseStore);
  }

  @Override
  public TransferResult<V, S> visitSwitchExpressionNode(
      SwitchExpressionNode n, TransferInput<V, S> vsTransferInput) {
    return visitLocalVariable(n.getSwitchExpressionVar(), vsTransferInput);
  }

  /**
   * Reverses the roles of the 'thenStore' and 'elseStore', unless the operand is a constant. The
   * then-store and else-store of a constant describe an earlier node; see {@link
   * #visitValueLiteral}.
   */
  @Override
  public TransferResult<V, S> visitConditionalNot(ConditionalNotNode n, TransferInput<V, S> in) {
    if (!in.containsTwoStores() || NodeUtils.constantBooleanValue(n.getOperand()) != null) {
      return createTransferResultKeepingStores(getValueFromFactory(n), in);
    }
    // The negation's then-store is the operand's else-store, and vice versa.
    S thenStore = in.getElseStore();
    S elseStore = in.getThenStore();
    return new ConditionalTransferResult<>(
        finishValue(getValueFromFactory(n), thenStore, elseStore), thenStore, elseStore);
  }

  /**
   * The input's then-store is that of {@code b}, and its else-store merges those of {@code a} and
   * {@code b}, so they describe {@code a && b}.
   */
  @Override
  public TransferResult<V, S> visitConditionalAnd(ConditionalAndNode n, TransferInput<V, S> in) {
    return createTransferResultKeepingStores(getValueFromFactory(n), in);
  }

  /**
   * The input's then-store merges those of {@code a} and {@code b}, and its else-store is that of
   * {@code b}, so they describe {@code a || b}.
   */
  @Override
  public TransferResult<V, S> visitConditionalOr(ConditionalOrNode n, TransferInput<V, S> in) {
    return createTransferResultKeepingStores(getValueFromFactory(n), in);
  }

  /** A cast has the value of its operand, which is evaluated just before it. */
  @Override
  public TransferResult<V, S> visitTypeCast(TypeCastNode n, TransferInput<V, S> in) {
    return createTransferResultKeepingStores(getValueFromFactory(n), in);
  }

  /** A marker evaluates nothing, so it does not change which node the input's stores describe. */
  @Override
  public TransferResult<V, S> visitMarker(MarkerNode n, TransferInput<V, S> in) {
    return createTransferResultKeepingStores(getValueFromFactory(n), in);
  }

  @Override
  public TransferResult<V, S> visitBitwiseAnd(BitwiseAndNode n, TransferInput<V, S> in) {
    TransferResult<V, S> result = createTransferResultOfBooleanOperator(n, in, (l, r) -> l && r);
    return result != null ? result : super.visitBitwiseAnd(n, in);
  }

  @Override
  public TransferResult<V, S> visitBitwiseOr(BitwiseOrNode n, TransferInput<V, S> in) {
    TransferResult<V, S> result = createTransferResultOfBooleanOperator(n, in, (l, r) -> l || r);
    return result != null ? result : super.visitBitwiseOr(n, in);
  }

  @Override
  public TransferResult<V, S> visitBitwiseXor(BitwiseXorNode n, TransferInput<V, S> in) {
    TransferResult<V, S> result = createTransferResultOfBooleanOperator(n, in, (l, r) -> l ^ r);
    return result != null ? result : super.visitBitwiseXor(n, in);
  }

  /** The truth table of a binary boolean operator. */
  @FunctionalInterface
  private interface BooleanOperator {
    /**
     * Returns the value of the operator for the given operands.
     *
     * @param left the left operand
     * @param right the right operand
     * @return the value of the operator
     */
    boolean apply(boolean left, boolean right);
  }

  /**
   * Returns a TransferResult for the given boolean operator, whose then-store and else-store are
   * derived from those of {@code in}. Returns null if {@code operatorNode} does not have boolean
   * operands, or if it is {@code ==} or {@code !=} with two boxed operands, which Java compares by
   * reference.
   *
   * <p>The then-store and else-store of {@code in} describe one of the operands, called the
   * described operand: the right operand, which is evaluated last, or the left operand if the right
   * operand is a constant (see {@link #visitValueLiteral}).
   *
   * <p>The result's then-store is the least upper bound of whichever of the described operand's
   * stores can hold when the operator is true. The described operand's then-store is included if
   * the described operand can be true when the operator is true, and is omitted otherwise.
   * Likewise, the described operand's else-store is included if the described operand can be false
   * when the operator is true, and is omitted otherwise. In determining this, the other operand can
   * be either true or false, unless it is a constant. The result's else-store is defined likewise,
   * for when the operator is false. For example, the then-store of {@code a & b} is the then-store
   * of {@code b}, and the then-store of {@code a == false} is the else-store of {@code a}.
   *
   * @param operatorNode a node for a binary operator
   * @param in the input to the transfer function for {@code operatorNode}
   * @param truthTable the truth table of the operator
   * @return a TransferResult for {@code operatorNode}, or null if its operands are not boolean
   *     values
   */
  private @Nullable TransferResult<V, S> createTransferResultOfBooleanOperator(
      BinaryOperationNode operatorNode, TransferInput<V, S> in, BooleanOperator truthTable) {
    Node leftN = operatorNode.getLeftOperand();
    Node rightN = operatorNode.getRightOperand();
    if (!TypesUtils.isBooleanType(leftN.getType())
        || !TypesUtils.isBooleanType(rightN.getType())
        // The CFG does not unbox two boxed operands of == or !=, which Java compares by reference.
        // Their references can differ even when their values are equal.
        || ((operatorNode instanceof EqualToNode || operatorNode instanceof NotEqualNode)
            && leftN.getType().getKind() != TypeKind.BOOLEAN
            && rightN.getType().getKind() != TypeKind.BOOLEAN)) {
      return null;
    }
    V value = getValueFromFactory(operatorNode);
    if (!in.containsTwoStores()) {
      return createTransferResult(value, in);
    }
    Boolean rightConstant = NodeUtils.constantBooleanValue(rightN);
    boolean describedIsLeft = rightConstant != null;
    // The value of the other operand, or null if it is not a constant.
    Boolean otherConstant =
        rightConstant != null ? rightConstant : NodeUtils.constantBooleanValue(leftN);
    boolean[] otherValues =
        otherConstant != null ? new boolean[] {otherConstant} : new boolean[] {true, false};
    // Which of the described operand's stores the result's then-store and else-store include.
    boolean thenIncludesThen = false;
    boolean thenIncludesElse = false;
    boolean elseIncludesThen = false;
    boolean elseIncludesElse = false;
    for (boolean otherValue : otherValues) {
      if (describedIsLeft
          ? truthTable.apply(true, otherValue)
          : truthTable.apply(otherValue, true)) {
        thenIncludesThen = true;
      } else {
        elseIncludesThen = true;
      }
      if (describedIsLeft
          ? truthTable.apply(false, otherValue)
          : truthTable.apply(otherValue, false)) {
        thenIncludesElse = true;
      } else {
        elseIncludesElse = true;
      }
    }
    // If the operator is never true, as for {@code a & false}, any then-store is sound, so use the
    // described operand's then-store, which is the most precise one at hand; likewise if the
    // operator is never false.
    S thenStore = lubOfIncludedStores(thenIncludesThen, thenIncludesElse, in, in.getThenStore());
    S elseStore =
        (thenIncludesThen && thenIncludesElse && elseIncludesThen && elseIncludesElse)
            // The two least upper bounds are the same; compute it once.
            ? thenStore.copy()
            : lubOfIncludedStores(elseIncludesThen, elseIncludesElse, in, in.getElseStore());
    return new ConditionalTransferResult<>(
        finishValue(value, thenStore, elseStore), thenStore, elseStore);
  }

  /**
   * Returns the least upper bound of the included stores among the then-store and else-store of
   * {@code in}, or {@code noneIncluded} if neither is included.
   *
   * @param includesThen true if the then-store of {@code in} is included
   * @param includesElse true if the else-store of {@code in} is included
   * @param in a transfer input that has a then-store and an else-store
   * @param noneIncluded the store to return if neither store is included
   * @return the least upper bound of the included stores, or {@code noneIncluded}
   */
  private S lubOfIncludedStores(
      boolean includesThen, boolean includesElse, TransferInput<V, S> in, S noneIncluded) {
    if (includesThen && includesElse) {
      return in.getThenStore().leastUpperBound(in.getElseStore());
    } else if (includesThen) {
      return in.getThenStore();
    } else if (includesElse) {
      return in.getElseStore();
    } else {
      return noneIncluded;
    }
  }

  @Override
  public TransferResult<V, S> visitEqualTo(EqualToNode n, TransferInput<V, S> p) {
    TransferResult<V, S> res = createTransferResultOfBooleanOperator(n, p, (l, r) -> l == r);
    if (res == null) {
      res = super.visitEqualTo(n, p);
    }

    Node leftN = n.getLeftOperand();
    Node rightN = n.getRightOperand();
    V leftV = p.getValueOfSubNode(leftN);
    V rightV = p.getValueOfSubNode(rightN);

    // if annotations differ, use the one that is more precise for both
    // sides (and add it to the store if possible)
    res = strengthenAnnotationOfEqualTo(res, leftN, rightN, leftV, rightV, false);
    res = strengthenAnnotationOfEqualTo(res, rightN, leftN, rightV, leftV, false);
    return res;
  }

  @Override
  public TransferResult<V, S> visitNotEqual(NotEqualNode n, TransferInput<V, S> p) {
    TransferResult<V, S> res = createTransferResultOfBooleanOperator(n, p, (l, r) -> l != r);
    if (res == null) {
      res = super.visitNotEqual(n, p);
    }

    Node leftN = n.getLeftOperand();
    Node rightN = n.getRightOperand();
    V leftV = p.getValueOfSubNode(leftN);
    V rightV = p.getValueOfSubNode(rightN);

    // if annotations differ, use the one that is more precise for both
    // sides (and add it to the store if possible)
    res = strengthenAnnotationOfEqualTo(res, leftN, rightN, leftV, rightV, true);
    res = strengthenAnnotationOfEqualTo(res, rightN, leftN, rightV, leftV, true);

    return res;
  }

  /**
   * Refines the annotation of {@code secondNode} if the annotation {@code secondValue} is less
   * precise than {@code firstValue}. This is possible if {@code secondNode} is an expression that
   * is tracked by the store (e.g., a local variable or a field). Clients usually call this twice
   * with {@code firstNode} and {@code secondNode} reversed, to refine each of them.
   *
   * <p>Note that when overriding this method, when a new type is inserted into the store, {@link
   * #splitAssignments} should be called, and the new type should be inserted into the store for
   * each of the resulting nodes.
   *
   * @param firstNode the node that might be more precise
   * @param secondNode the node whose type to possibly refine
   * @param firstValue the abstract value that might be more precise, or null if it is unknown
   * @param secondValue the abstract value that might be less precise, or null if it is unknown
   * @param res the previous result
   * @param notEqualTo if true, indicates that the logic is flipped (i.e., the information is added
   *     to the {@code elseStore} instead of the {@code thenStore}) for a not-equal comparison
   * @return the conditional transfer result (if information has been added), or {@code res}
   */
  protected TransferResult<V, S> strengthenAnnotationOfEqualTo(
      TransferResult<V, S> res,
      Node firstNode,
      Node secondNode,
      @Nullable V firstValue,
      @Nullable V secondValue,
      boolean notEqualTo) {
    if (firstValue != null) {
      // Do not insert a fact that might name a variable that an operand reassigns:  the value
      // might have been computed before the reassignment, so the fact would be stale.  Such facts
      // are removed as when a variable is reassigned (see valueNotNaming); if no informative value
      // remains, nothing is inserted.  CFAbstractValue.mightName examines both the annotations and
      // other facts of the value, such as those of a KeyForValue.
      @Nullable V valueToInsert =
          analysis.getTypeFactory().getDependentTypesHelper().hasDependentAnnotations()
              ? withoutFactsNaming(firstValue, variablesAssignedIn(firstNode, secondNode))
              : firstValue;
      // Only need to insert if the second value is actually different.
      if (valueToInsert != null && !valueToInsert.equals(secondValue)) {
        List<Node> secondParts = splitAssignments(secondNode);
        for (Node secondPart : secondParts) {
          JavaExpression secondInternal = JavaExpression.fromNode(secondPart);
          if (!secondInternal.isDeterministic(analysis.atypeFactory)
              || mightDenoteOtherValueAfter(secondPart, secondInternal, firstNode, secondNode)) {
            continue;
          }
          if (CFAbstractStore.canInsertJavaExpression(secondInternal)) {
            S thenStore = res.getThenStore();
            S elseStore = res.getElseStore();
            if (notEqualTo) {
              elseStore.insertValue(secondInternal, valueToInsert);
            } else {
              thenStore.insertValue(secondInternal, valueToInsert);
            }
            // To handle `(a = b = c) == x`, repeat for all insertable receivers of
            // split assignments instead of returning.
            res = new ConditionalTransferResult<>(res.getResultValue(), thenStore, elseStore);
          }
        }
      }
    }
    return res;
  }

  /**
   * Returns true if, after the comparison of {@code firstNode} and {@code secondNode}, the
   * expression {@code partExpr} might denote a different value than the one that was compared,
   * because an operand reassigns a variable that it names. For example, in {@code x == pick(m, key,
   * x = "missing")}, the comparison reads {@code x} before the second operand reassigns it, so a
   * fact learned from the comparison must not be stored for the new value of {@code x}. This is
   * conservative: it also returns true for {@code pick(x = "missing") == x}, which reads {@code x}
   * after the assignment, because the order of the operands is not known.
   *
   * <p>An assignment target within an operand, such as {@code a} in {@code (a = b) == c}, has as
   * its new value the value that was compared. For it, this method returns true only if an operand
   * might reassign a variable that determines which variable or element it denotes, such as {@code
   * k} in {@code (rows[k] = f(k = 1)) == saved}, or if the other operand might reassign it. It does
   * so even if the checker has no dependent annotations: in the example, the comparison describes
   * the element {@code rows[0]}, but the expression {@code rows[k]} denotes {@code rows[1]}
   * afterward.
   *
   * <p>Likewise, in the field copy {@code (a.f = b.f) == c}, the assignment does not make {@code
   * b.f} denote a different value than the one that was compared, even if {@code a} and {@code b}
   * are the same object: the assignment stores the value of {@code b.f}.
   *
   * @param part a part of {@code firstNode} or {@code secondNode} (see {@link #splitAssignments})
   * @param partExpr the Java expression for {@code part}
   * @param firstNode an operand of a comparison
   * @param secondNode the other operand of the comparison
   * @return true if {@code partExpr} might denote a different value after the comparison than the
   *     one that was compared
   */
  protected boolean mightDenoteOtherValueAfter(
      Node part, JavaExpression partExpr, Node firstNode, Node secondNode) {
    DependentTypesHelper dependentTypesHelper = analysis.getTypeFactory().getDependentTypesHelper();
    if (!part.isLValue()) {
      if (!dependentTypesHelper.mightNameVariableAssignedIn(
          partExpr.toString(), firstNode, secondNode)) {
        return false;
      }
      // An operand might assign a variable that `partExpr` names.  That is harmless if `part` is a
      // field access whose receiver is unchanged, and the only assignments that might assign the
      // field are those that store the value of `part`, as in `a.f = b.f`.
      return !(part instanceof FieldAccessNode
          && partExpr instanceof FieldAccess fieldAccess
          && !dependentTypesHelper.mightNameVariableAssignedIn(
              fieldAccess.getReceiver().toString(), firstNode, secondNode)
          && !mightAssignOtherValue(part, partExpr, firstNode)
          && !mightAssignOtherValue(part, partExpr, secondNode));
    }
    // `part` is the target of an assignment within one operand.  Examine the variables that
    // determine which variable or element it denotes:  the assignment to the target itself does not
    // change that.  This matters even if the checker has no dependent annotations, because the
    // target might denote a different location than the one that the assignment wrote.
    if (partExpr instanceof FieldAccess fieldAccess) {
      if (dependentTypesHelper.mightNameVariableAssignedIn(
          fieldAccess.getReceiver().toString(), firstNode, secondNode)) {
        return true;
      }
    } else if (partExpr instanceof ArrayAccess arrayAccess) {
      if (dependentTypesHelper.mightNameVariableAssignedIn(
              arrayAccess.getArray().toString(), firstNode, secondNode)
          || dependentTypesHelper.mightNameVariableAssignedIn(
              arrayAccess.getIndex().toString(), firstNode, secondNode)) {
        return true;
      }
    } else if (!(partExpr instanceof LocalVariable)) {
      return true;
    }
    // The other operand might reassign the target after the comparison has read it.
    Node otherOperand = containsNode(firstNode, part) ? secondNode : firstNode;
    return dependentTypesHelper.mightNameVariableAssignedIn(partExpr.toString(), otherOperand);
  }

  /**
   * Returns true if {@code operand} might assign a variable that {@code partExpr} names, other than
   * by an assignment that stores the value of {@code part}. If {@code part} is the final right-hand
   * side of {@code operand}, as {@code b.f} is in {@code a.f = (c.f = b.f)}, then each of the
   * assignments that {@link #splitAssignments} splits stores the value of {@code part}.
   *
   * @param part a part of an operand of a comparison, which is not an assignment target
   * @param partExpr the Java expression for {@code part}
   * @param operand an operand of the comparison
   * @return true if {@code operand} might assign a variable that {@code partExpr} names, other than
   *     by an assignment that stores the value of {@code part}
   */
  private boolean mightAssignOtherValue(Node part, JavaExpression partExpr, Node operand) {
    DependentTypesHelper dependentTypesHelper = analysis.getTypeFactory().getDependentTypesHelper();
    String partString = partExpr.toString();
    Node rest = operand;
    if (containsNode(operand, part)) {
      while (rest instanceof AssignmentNode assignment) {
        // Evaluating the target might itself perform assignments, as in `pick(c.f = d).f = b.f`.
        if (dependentTypesHelper.mightNameVariableAssignedIn(partString, assignment.getTarget())) {
          return true;
        }
        rest = assignment.getExpression();
      }
    }
    return dependentTypesHelper.mightNameVariableAssignedIn(partString, rest);
  }

  /**
   * Returns true if {@code part} is one of the nodes that {@link #splitAssignments} returns for
   * {@code operand}.
   *
   * @param operand a node, possibly an assignment node
   * @param part a node
   * @return true if {@code part} is a part of {@code operand}
   */
  @SuppressWarnings("interning:not.interned") // reference equality of nodes
  private boolean containsNode(Node operand, Node part) {
    for (Node n : splitAssignments(operand)) {
      if (n == part) {
        return true;
      }
    }
    return false;
  }

  /**
   * Takes a node, and either returns the node itself again (as a singleton list), or if the node is
   * an assignment node, returns the lhs and rhs (where splitAssignments is applied recursively to
   * the rhs -- that is, it is possible that the rhs does not appear in the result, but rather its
   * lhs and rhs do).
   *
   * @param node possibly an assignment node
   * @return a list containing all the right- and left-hand sides in the given assignment node; it
   *     contains just the node itself if it is not an assignment
   */
  @SideEffectFree
  protected List<Node> splitAssignments(Node node) {
    if (node instanceof AssignmentNode a) {
      List<Node> result = new ArrayList<>(2);
      result.add(a.getTarget());
      result.addAll(splitAssignments(a.getExpression()));
      return result;
    } else {
      return Collections.singletonList(node);
    }
  }

  @Override
  public TransferResult<V, S> visitAssignment(AssignmentNode n, TransferInput<V, S> in) {
    Node lhs = n.getTarget();
    Node rhs = n.getExpression();

    V rhsValue = in.getValueOfSubNode(rhs);

    if (shouldPerformWholeProgramInference(n.getTree(), lhs.getTree())) {
      // Fields defined in interfaces are LocalVariableNodes with ElementKind of FIELD.
      if (lhs instanceof FieldAccessNode
          || (lhs instanceof LocalVariableNode lhsLvn
              && lhsLvn.getElement().getKind() == ElementKind.FIELD)) {
        // Updates inferred field type
        analysis.atypeFactory.getWholeProgramInference().updateFromFieldAssignment(lhs, rhs);
      } else if (lhs instanceof LocalVariableNode lhsLvn2
          && lhsLvn2.getElement().getKind() == ElementKind.PARAMETER) {
        // lhs is a formal parameter of some method
        VariableElement param = lhsLvn2.getElement();
        WholeProgramInference wpi = analysis.atypeFactory.getWholeProgramInference();
        assert wpi != null
            : "@AssumeAssertion(nullness): shouldPerformWholeProgramInference returned true";
        wpi.updateFromFormalParameterAssignment(lhsLvn2, rhs, param);
      }
    }

    if (n.isSynthetic() && in.containsTwoStores()) {
      // This is a synthetic assignment node created for a ternary expression. In this case
      // the `then` and `else` store are not merged.
      S thenStore = in.getThenStore();
      S elseStore = in.getElseStore();
      @Nullable V thenValue = processCommonAssignment(in, lhs, rhs, thenStore, rhsValue);
      @Nullable V elseValue = processCommonAssignment(in, lhs, rhs, elseStore, rhsValue);
      @Nullable V targetValue =
          (thenValue == null || elseValue == null) ? null : thenValue.leastUpperBound(elseValue);
      return new ConditionalTransferResult<>(
          finishValue(targetValue, thenStore, elseStore), thenStore, elseStore);
    } else {
      S store = in.getRegularStore();
      @Nullable V targetValue = processCommonAssignment(in, lhs, rhs, store, rhsValue);
      return new RegularTransferResult<>(finishValue(targetValue, store), store);
    }
  }

  @Override
  public TransferResult<V, S> visitReturn(ReturnNode n, TransferInput<V, S> p) {
    // The then-store and else-store describe the returned expression. They are used to check
    // conditional postconditions.
    TransferResult<V, S> result = createTransferResultKeepingStores(getValueFromFactory(n), p);

    if (shouldPerformWholeProgramInference(n.getTree())) {
      // Retrieves class containing the method
      ClassTree classTree = analysis.getEnclosingClass(n.getTree());
      // classTree is null e.g. if this is a return statement in a lambda.
      if (classTree == null) {
        return result;
      }
      ClassSymbol classSymbol = (ClassSymbol) TreeUtils.elementFromDeclaration(classTree);

      ExecutableElement methodElem =
          TreeUtils.elementFromDeclaration(analysis.getEnclosingMethod(n.getTree()));

      Map<AnnotatedDeclaredType, ExecutableElement> overriddenMethods =
          AnnotatedTypes.overriddenMethods(
              analysis.atypeFactory.getElementUtils(), analysis.atypeFactory, methodElem);

      // Updates the inferred return type of the method
      analysis
          .atypeFactory
          .getWholeProgramInference()
          .updateFromReturn(
              n, classSymbol, analysis.getEnclosingMethod(n.getTree()), overriddenMethods);
    }

    return result;
  }

  @Override
  public TransferResult<V, S> visitLambdaResultExpression(
      LambdaResultExpressionNode n, TransferInput<V, S> in) {
    // The result is evaluated just before this node, so the input already describes it.  The
    // result's value was already passed to finishValue() when the result was visited, so do not
    // pass it to finishValue() again.
    V value = in.getValueOfSubNode(n.getResult());
    if (in.containsTwoStores()) {
      return new ConditionalTransferResult<>(value, in.getThenStore(), in.getElseStore());
    } else {
      return new RegularTransferResult<>(value, in.getRegularStore());
    }
  }

  /**
   * Determines the abstract value of the right-hand side and updates the store accordingly.
   *
   * <p>If the target is a local variable or a field, this also removes from the store each value
   * that might name the target (see {@link CFAbstractStore#removeValuesThatMightName}), or replaces
   * it by the value that {@link #valueNotNaming} returns, if that value has an annotation other
   * than top. If {@code rhsValue} itself might name the target (see {@link
   * CFAbstractValue#mightName}), the target gets the value that {@link #valueNotNaming} returns:
   * the annotation names the target's value before the assignment, but after the assignment the
   * same text would name the new value. A self-assignment to a pure target, such as {@code a = a},
   * does not change the target's value, so it neither removes nor replaces the values that might
   * name the target, and the target gets {@code rhsValue}. The store is otherwise updated as for
   * any assignment (see {@link CFAbstractStore#updateForAssignment}).
   *
   * @param in the store(s) before the assignment
   * @param lhs the left-hand side of the assignment
   * @param rhs the right-hand side of the assignment
   * @param store the regular input store (from {@code in})
   * @param rhsValue the value of the right-hand side of the assignment, or null if it has none
   * @return the abstract value of the assignment expression, or null if it has none. This is {@code
   *     rhsValue}, unless that might name the target, in which case it is the result of {@link
   *     #valueNotNaming}, or if that is null, {@code rhsValue} with each annotation that might name
   *     the target replaced by top. It is the value that the store holds for the target (except in
   *     the last case, where the store holds no value for the target), if the store retains a value
   *     for the target; the store might not, as for an array element under concurrent semantics.
   */
  protected @Nullable V processCommonAssignment(
      TransferInput<V, S> in, Node lhs, Node rhs, S store, @Nullable V rhsValue) {

    @Nullable V targetValue = rhsValue;
    // The value of the assignment expression.  It differs from targetValue only if targetValue is
    // null because valueNotNaming returned null.
    @Nullable V assignmentValue = rhsValue;
    JavaExpression target = JavaExpression.fromNode(lhs);
    VariableElement variable =
        target instanceof LocalVariable localVariable
            ? localVariable.getElement()
            : target instanceof FieldAccess fieldAccess ? fieldAccess.getField() : null;
    DependentTypesHelper dependentTypesHelper = analysis.getTypeFactory().getDependentTypesHelper();
    if (variable != null
        && dependentTypesHelper.hasDependentAnnotations()
        && !isSelfAssignment(target, lhs, rhs)) {
      Tree lhsTree = lhs.getTree();
      TreePath path = lhsTree == null ? null : analysis.getTypeFactory().getPath(lhsTree);
      store.removeValuesThatMightName(
          variable, path, value -> informativeValueNotNaming(value, variable, path));
      if (targetValue != null && targetValue.mightName(variable, path)) {
        V namingValue = targetValue;
        targetValue = valueNotNaming(namingValue, variable, path);
        assignmentValue =
            targetValue != null ? targetValue : withTopForNaming(namingValue, variable, path);
      }
    }

    // update information in the store
    store.updateForAssignment(lhs, targetValue);
    return assignmentValue;
  }

  /**
   * Returns {@code value}, with each annotation that might name {@code variable} replaced by the
   * top annotation of its hierarchy. This is the value of an assignment expression for which {@link
   * #valueNotNaming} returns null. Returning null instead would be unsound: one tree can correspond
   * to several nodes, as in a {@code finally} block, and {@link
   * org.checkerframework.dataflow.analysis.AnalysisResult#getValue(Tree)} ignores the null values
   * of nodes, so the value of another node would be used for the tree.
   *
   * @param value an abstract value that might name {@code variable}
   * @param variable a local variable (including a formal parameter) or a field that is assigned
   * @param path the location of the assignment, at which to parse the expressions in the
   *     annotations, or null if it is not known
   * @return {@code value}, with each annotation that might name {@code variable} replaced by top,
   *     or null if no such value can be created
   */
  private @Nullable V withTopForNaming(V value, VariableElement variable, @Nullable TreePath path) {
    DependentTypesHelper dependentTypesHelper = analysis.getTypeFactory().getDependentTypesHelper();
    QualifierHierarchy qualHierarchy = analysis.getTypeFactory().getQualifierHierarchy();
    AnnotationMirrorSet annos = new AnnotationMirrorSet();
    for (AnnotationMirror anno : value.getAnnotations()) {
      annos.add(
          dependentTypesHelper.mightName(anno, variable, path)
              ? qualHierarchy.getTopAnnotation(anno)
              : anno);
    }
    return analysis.createAbstractValue(annos, value.getUnderlyingType());
  }

  /**
   * Returns true if assigning {@code rhs} to {@code target} does not change the value of {@code
   * target}, as in {@code a = a}. Returns false if a part of {@code target} is not deterministic
   * and side-effect-free, if {@code lhs} or {@code rhs} evaluates a qualifying expression of a
   * static member that a {@link JavaExpression} does not represent (see {@link
   * DependentTypesHelper#isSelfAssignment}), or if {@code lhs} and {@code rhs} do not perform the
   * same conversions at corresponding positions (see {@link #sameConversions}), because a
   * conversion might change a value. For example, {@code end = (int) end}, where {@code end} is a
   * {@code long}, changes {@code end}, and {@code a[(short) x] = a[x]} might assign a different
   * element than it reads. Under concurrent semantics, also returns false if another thread might
   * reassign a variable that selects the target, as {@code k} in {@code a[k] = a[k]} if {@code k}
   * is a field.
   *
   * @param target the Java expression for {@code lhs}
   * @param lhs the left-hand side of an assignment
   * @param rhs the right-hand side of the assignment
   * @return true if the assignment does not change the value of {@code target}
   */
  private boolean isSelfAssignment(JavaExpression target, Node lhs, Node rhs) {
    // JavaExpression.fromNode ignores conversions, so check for them first.
    if (!sameConversions(lhs, rhs, new IdentityHashMap<>())) {
      return false;
    }
    // The trees are needed to detect qualifying expressions that JavaExpression.fromNode discards.
    Tree lhsTree = lhs.getTree();
    Tree rhsTree = rhs.getTree();
    if (lhsTree == null || rhsTree == null) {
      return false;
    }
    return analysis
        .getTypeFactory()
        .getDependentTypesHelper()
        .isSelfAssignment(
            lhsTree, rhsTree, target, JavaExpression.fromNode(rhs), !sequentialSemantics);
  }

  /**
   * Returns true if {@code left} and {@code right} perform the same conversions at corresponding
   * positions: corresponding conversions are of the same kind and to the same type. For example,
   * for a method {@code pick(long)}, both sides of {@code pick(0).arr = pick(0).arr} widen {@code
   * 0} to {@code long}, but in {@code pick((short) x).arr = pick(x).arr} only the left-hand side
   * converts {@code x}. A string conversion is never considered the same as another, because it
   * might call a {@code toString} method that is not deterministic.
   *
   * <p>Operands correspond only if the nodes that contain them are of the same class. Where
   * corresponding nodes are of different classes, as an implicit and an explicit {@code this} are,
   * neither may contain a conversion. This method does not otherwise compare the nodes; the caller
   * compares them as Java expressions.
   *
   * <p>Each node of {@code left} is compared at most once: in the control flow graph, one node can
   * be an operand of several nodes, as the target of a prefix increment such as {@code ++a[0]} is
   * both the target of its assignment and an operand of its addition, so without this a nested
   * increment would be compared a number of times exponential in its depth.
   *
   * @param left a node
   * @param right a node
   * @param compared maps each node of {@code left} that has already been compared to the node of
   *     {@code right} to which it was compared and with which it has the same conversions; is
   *     side-effected by this method
   * @return true if {@code left} and {@code right} perform the same conversions at corresponding
   *     positions
   */
  private boolean sameConversions(Node left, Node right, Map<Node, Node> compared) {
    Node previous = compared.get(left);
    if (previous != null) {
      @SuppressWarnings("interning:not.interned") // `compared` maps to nodes by identity
      boolean sameNode = previous == right;
      return sameNode;
    }
    boolean same;
    if (left.getClass() != right.getClass()) {
      same = !containsConversion(left) && !containsConversion(right);
    } else if (left instanceof StringConversionNode) {
      same = false;
    } else if ((left instanceof WideningConversionNode
            || left instanceof NarrowingConversionNode
            || left instanceof TypeCastNode)
        && !analysis
            .getTypeFactory()
            .getProcessingEnv()
            .getTypeUtils()
            .isSameType(left.getType(), right.getType())) {
      same = false;
    } else {
      List<Node> leftOperands = new ArrayList<>(left.getOperands());
      List<Node> rightOperands = new ArrayList<>(right.getOperands());
      if (leftOperands.size() != rightOperands.size()) {
        same = !containsConversion(left) && !containsConversion(right);
      } else {
        same = true;
        for (int i = 0; i < leftOperands.size(); i++) {
          if (!sameConversions(leftOperands.get(i), rightOperands.get(i), compared)) {
            same = false;
            break;
          }
        }
      }
    }
    if (same) {
      compared.put(left, right);
    }
    return same;
  }

  /**
   * Returns true if {@code node} is a conversion.
   *
   * @param node a node
   * @return true if {@code node} is a conversion
   */
  private static boolean isConversion(Node node) {
    return node instanceof WideningConversionNode
        || node instanceof NarrowingConversionNode
        || node instanceof StringConversionNode
        || node instanceof TypeCastNode;
  }

  /**
   * Returns true if {@code node} or one of its operands, at any depth, is a conversion.
   *
   * @param node a node
   * @return true if {@code node} or one of its operands is a conversion
   */
  private static boolean containsConversion(Node node) {
    return containsConversion(node, Collections.newSetFromMap(new IdentityHashMap<>()));
  }

  /**
   * Returns true if {@code node} or one of its operands, at any depth, is a conversion. Each node
   * is visited at most once, for the reason given in {@link #sameConversions}.
   *
   * @param node a node
   * @param visited the nodes that have already been visited; is side-effected by this method
   * @return true if {@code node} or one of its operands is a conversion
   */
  private static boolean containsConversion(Node node, Set<Node> visited) {
    if (!visited.add(node)) {
      return false;
    }
    if (isConversion(node)) {
      return true;
    }
    for (Node operand : node.getOperands()) {
      if (containsConversion(operand, visited)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the result of {@link #valueNotNaming}, or null if that is null or is not informative
   * (see {@link #isInformative}). This is the value that replaces a value in the store that might
   * name an assigned variable. A value that conveys no information would hide the declared type of
   * the expression, which might be more precise.
   *
   * @param value an abstract value that has a dependent type annotation that might name {@code
   *     variable}
   * @param variable a local variable (including a formal parameter) or a field that is assigned
   * @param path the location of the assignment, at which to parse the expressions in the
   *     annotations, or null if it is not known
   * @return a supertype of {@code value} that does not name {@code variable} and that is
   *     informative, or null
   */
  private @Nullable V informativeValueNotNaming(
      V value, VariableElement variable, @Nullable TreePath path) {
    V result = valueNotNaming(value, variable, path);
    return result != null && isInformative(result) ? result : null;
  }

  /**
   * Returns true if {@code value} conveys information, so that it is worth storing in place of a
   * value that might name an assigned variable (see {@link #valueNotNaming}). This implementation
   * returns true if {@code value} has an annotation other than top. A subclass whose abstract value
   * holds facts outside its annotations should override this method to account for them.
   *
   * @param value an abstract value
   * @return true if {@code value} conveys information
   */
  protected boolean isInformative(V value) {
    QualifierHierarchy qualHierarchy = analysis.getTypeFactory().getQualifierHierarchy();
    for (AnnotationMirror anno : value.getAnnotations()) {
      if (!qualHierarchy.isTop(anno)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns a value that is a supertype of {@code value} and that has no dependent type annotation
   * that might name {@code variable} (see {@link DependentTypesHelper#mightName}), or null if this
   * transfer function cannot compute one. For example, a type system whose annotation is a
   * conjunction of facts, such as {@code @LessThan({"a", "b"})}, can drop each fact that names
   * {@code variable}. This implementation returns null.
   *
   * <p>{@link #processCommonAssignment} uses the result both as the new value of the assigned
   * variable and as the replacement for each value in the store that might name the variable.
   *
   * @param value an abstract value that has a dependent type annotation that might name {@code
   *     variable}
   * @param variable a local variable (including a formal parameter) or a field that is assigned
   * @param path the location of the assignment, at which to parse the expressions in the
   *     annotations, or null if it is not known
   * @return a supertype of {@code value} that does not name {@code variable}, or null
   */
  protected @Nullable V valueNotNaming(V value, VariableElement variable, @Nullable TreePath path) {
    return null;
  }

  @Override
  public TransferResult<V, S> visitObjectCreation(ObjectCreationNode n, TransferInput<V, S> p) {
    NewClassTree newClassTree = n.getTree();
    ExecutableElement constructorElt = TreeUtils.getSuperConstructor(newClassTree);
    if (shouldPerformWholeProgramInference(n.getTree())) {
      // Can't infer annotations on an anonymous constructor, so use the super constructor.
      // The super constructor's parameters correspond to `n.getArguments()`.  For
      // `outer.new Inner(...) {...}`, the anonymous constructor has an extra first parameter for
      // `outer`, but `n` stores `outer` separately from its arguments.
      WholeProgramInference wpi = analysis.atypeFactory.getWholeProgramInference();
      assert wpi != null
          : "@AssumeAssertion(nullness): shouldPerformWholeProgramInference returned true";
      wpi.updateFromObjectCreation(
          "<unknown from visitObjectCreation>", n, constructorElt, p.getRegularStore());
    }
    // If `p` has a then-store and an else-store, `p.getRegularStore()` returns a new store.
    // Therefore, the result must use `store` rather than the stores of `p`.
    S store = p.getRegularStore();
    store.updateForObjectCreation(n);
    List<List<JavaExpression>> clearedSelectorAliases = unrefineSwitchSelectorAliases(n, store);
    // add new information based on postcondition
    processPostconditions(n, store, constructorElt, newClassTree);
    if (TreeUtils.hasInstanceInitializer(newClassTree.getClassBody())) {
      // The anonymous class's instance initializers run after the superclass constructor, so they
      // might invalidate its postconditions.
      store.updateForObjectCreation(n);
    }
    if (!clearedSelectorAliases.isEmpty()) {
      shareFreshRefinementsAmongAliases(clearedSelectorAliases, store);
    }
    return new RegularTransferResult<>(finishValue(getValueFromFactory(n), store), store);
  }

  @Override
  public TransferResult<V, S> visitMethodInvocation(
      MethodInvocationNode n, TransferInput<V, S> in) {

    S store = in.getRegularStore();

    ExecutableElement method = n.getTarget().getMethod();

    // Perform WPI before the store has been side-effected.
    if (shouldPerformWholeProgramInference(n.getTree(), method)) {
      // Updates the inferred parameter types of the invoked method.
      analysis.atypeFactory.getWholeProgramInference().updateFromMethodInvocation(n, method, store);
    }

    ExpressionTree invocationTree = n.getTree();

    // Determine the abstract value for the method call.
    // look up the call's value from factory
    V factoryValue;
    if (invocationTree != null) {
      factoryValue = getValueFromFactory(invocationTree, n);
    } else if (n.isBoxing() && n.getIterableExpression() == null) {
      // The boxing call has no tree.  Use the declared return type of the boxing method, which is
      // what the type factory gives a call with a tree.  Then the call has a value even if neither
      // the store nor the operand has one.
      factoryValue =
          analysis.createAbstractValue(
              analysis.atypeFactory.getAnnotatedType(method).getReturnType());
    } else {
      factoryValue = null;
    }
    // look up the call's value in the store (if possible)
    V storeValue = store.getValue(n);
    V resValue = moreSpecificValue(factoryValue, storeValue);
    // For a boxing or unboxing conversion, do not store the adapted value that is computed below:
    // a later conversion of the same value would read it from the store and adapt it again, and a
    // later explicit call such as `x.intValue()` would get the adapted value.  Instead, store the
    // unadapted value, so that a postcondition about the call, such as one about
    // `Integer.valueOf(#1)`, can read it.  For the boxing or unboxing of an enhanced for loop's
    // element, `factoryValue` is the element before the conversion, which is not the call's value,
    // so keep just the store's value.
    V unadaptedValue =
        ((n.isUnboxing() || n.isBoxing()) && n.getIterableExpression() != null)
            ? storeValue
            : resValue;
    if (n.isUnboxing()) {
      // For an unboxing call such as `x.intValue()`, `factoryValue` (the type that the type
      // factory computes for the call) comes from the declared return type of `intValue()`, which
      // lacks the qualifiers of `x`.  So also use the qualifiers of `x`, the value being unboxed.
      // Where the two are incomparable, the qualifier of `x` wins, because the declared return
      // type, such as `@FenumUnqualified int`, says nothing about `x`.
      V operandValue = in.getValueOfSubNode(n.getTarget().getReceiver());
      // Adapt `factoryValue` too, so that its qualifiers cannot override the qualifiers that
      // `getUnboxedAnnotations` gives the unboxed value.  For the unboxing of an enhanced for
      // loop's element, as in `for (int x : anIntegerArray)`, `factoryValue` is the type of the
      // element before unboxing, such as `@Interned Integer`.  Otherwise, `factoryValue` is the
      // declared return type of the unboxing method, such as `@NotPromoted int`.  Adapt
      // `storeValue` as well:  the unboxing call has the same key in the store as an explicit call
      // such as `x.intValue()`, whose stored value has not been adapted for unboxing.  (A
      // conversion does not store its adapted value; see `unadaptedValue` above.)
      // In each hierarchy that `getUnboxedAnnotations` omits, the unboxed value has the qualifier
      // of `fallback`.
      V fallback = resValue;
      if (n.getIterableExpression() != null) {
        // For the unboxing of an enhanced for loop's element, `factoryValue` is the element before
        // unboxing.  If its type is a type variable, such as `T` for `List<T>`, then it and
        // `storeValue` might lack a qualifier in some hierarchy.  In each such hierarchy, use the
        // declared return type of the unboxing method.
        V declaredValue =
            analysis.createAbstractValue(
                analysis.atypeFactory.getAnnotatedType(method).getReturnType());
        if (fallback == null) {
          fallback = declaredValue;
        } else if (declaredValue != null) {
          V completedFallback =
              createAbstractValue(fallback.getAnnotations(), n.getType(), declaredValue);
          if (completedFallback != null) {
            fallback = completedFallback;
          }
        }
      }
      resValue =
          moreSpecificValue(
              getUnboxedValue(n.getType(), factoryValue, fallback),
              getUnboxedValue(n.getType(), storeValue, fallback));
      // If the adapted `factoryValue` and `storeValue` exist, their qualifiers complete the adapted
      // operand value.  Otherwise, as for a call that has no tree, `fallback` does.
      resValue =
          moreSpecificValue(
              getUnboxedValue(n.getType(), operandValue, resValue != null ? resValue : fallback),
              resValue);
    } else if (n.isBoxing()) {
      // For a boxing call such as `Integer.valueOf(x)`, `factoryValue` comes from the declared
      // return type of `valueOf()`, which lacks the qualifiers of `x`.  So also use the qualifiers
      // of `x`, the value being boxed.  Where the two are incomparable, the qualifier of `x` wins.
      V operandValue = in.getValueOfSubNode(n.getArgument(0));
      // In each hierarchy that `getBoxedAnnotations` omits, the boxed value has the qualifier of
      // `fallback`.
      // For the boxing of an enhanced for loop's element, as in `for (Integer x : anIntArray)`,
      // `factoryValue` is the type of the element before boxing, such as `@Interned int`, so it is
      // no fallback; use the store's value.
      V fallback = (n.getIterableExpression() != null) ? storeValue : resValue;
      if (fallback == null) {
        // Neither the type factory nor the store supplies a fallback, as for an enhanced for loop.
        // Use the declared return type of the boxing method.
        fallback =
            analysis.createAbstractValue(
                analysis.atypeFactory.getAnnotatedType(method).getReturnType());
      }
      // Adapt `factoryValue` and `storeValue`, so that their qualifiers cannot override the
      // qualifiers that `getBoxedAnnotations` gives the boxed value.  For the boxing of an enhanced
      // for loop's element, `factoryValue` is the element before boxing.  Otherwise,
      // `factoryValue` is the declared return type of the boxing method, and `storeValue` is the
      // value of an explicit call such as `Integer.valueOf(x)`, which has the same key in the
      // store.
      resValue =
          moreSpecificValue(
              getBoxedValue(n.getType(), factoryValue, fallback),
              getBoxedValue(n.getType(), storeValue, fallback));
      // If the adapted `factoryValue` and `storeValue` exist, their qualifiers complete the adapted
      // operand value.  Otherwise, `fallback` does.
      resValue =
          moreSpecificValue(
              getBoxedValue(n.getType(), operandValue, resValue != null ? resValue : fallback),
              resValue);
    }

    // Create the exceptional stores before `store` is updated with facts that hold only if the
    // method returns normally, such as its postconditions and the value of the method call.
    S exceptionalStore = store.copy();
    if (!analysis.atypeFactory.isSideEffectFree(method)) {
      // The method might have side effects before it throws an exception.  The method call has no
      // value on the exceptional paths.
      exceptionalStore.updateForMethodCall(n, null);
      unrefineSwitchSelectorAliases(n, exceptionalStore);
    }
    Map<TypeMirror, S> exceptionalStores = makeExceptionalStores(n, exceptionalStore);

    store.updateForMethodCall(n, unadaptedValue);
    List<List<JavaExpression>> clearedSelectorAliases = unrefineSwitchSelectorAliases(n, store);

    // add new information based on postcondition
    processPostconditions(n, store, method, invocationTree);

    S thenStore = store;
    S elseStore = thenStore.copy();

    // add new information based on conditional postcondition
    processConditionalPostconditions(n, method, invocationTree, thenStore, elseStore);

    if (!clearedSelectorAliases.isEmpty()) {
      shareFreshRefinementsAmongAliases(clearedSelectorAliases, thenStore);
      shareFreshRefinementsAmongAliases(clearedSelectorAliases, elseStore);
    }

    return new ConditionalTransferResult<>(
        finishValue(resValue, thenStore, elseStore), thenStore, elseStore, exceptionalStores);
  }

  /**
   * Returns a store for each exceptional path out of the block that contains {@code node}.
   *
   * @param node a node that might throw an exception
   * @param store the store that holds if {@code node} throws an exception
   * @return a map from each exception type that {@code node} might throw to a copy of {@code
   *     store}. The keys are those of {@link ExceptionBlock#getExceptionalSuccessors()}.
   */
  private Map<TypeMirror, S> makeExceptionalStores(Node node, S store) {
    if (!(node.getBlock() instanceof ExceptionBlock block)) {
      // This can happen in some weird (buggy?) cases:
      // see https://github.com/typetools/checker-framework/issues/3585
      return Collections.emptyMap();
    }
    Map<TypeMirror, S> result = new LinkedHashMap<>();
    for (TypeMirror exceptionType : block.getExceptionalSuccessors().keySet()) {
      result.put(exceptionType, store.copy());
    }
    return result;
  }

  /**
   * If the method call {@code n} is in a case label or a guard of a switch, and it might change the
   * value of one part of the switch selector expression, then removes the refinements of all the
   * stable parts (see {@link #isStableSelectorPart}) and of the switch temporary variable from
   * {@code store}. The parts of an assignment selector, such as {@code saved} and {@code xs} in
   * {@code switch (saved = xs)}, and the switch temporary variable are aliases (see {@link
   * #splitAssignments}). The store does not know that, so after a call to a method that is
   * annotated as {@code @SideEffectsOnly("#1")}, such as {@code clearOnly(saved)}, it keeps the
   * refinements of {@code xs} and of the switch temporary variable, which are stale. A later case's
   * binding variable must not receive a stale refinement (see {@link #computeMatchedValue}).
   * Conversely, after a call such as {@code ensureOnly(xs)}, whose postcondition refines {@code
   * xs}, the switch temporary variable keeps its older, possibly weaker value, which must not
   * weaken the fresh refinement that the binding variable receives.
   *
   * <p>The binding variable of a type pattern in the case whose label or guard contains {@code n},
   * such as {@code first} in {@code case List<String> first when clearOnly(first)}, is another
   * alias, so this method treats it like a part of the selector expression.
   *
   * <p>This method leaves the refinement of a part that is not stable, such as a field, unless the
   * call might change it (in which case {@link CFAbstractStore#updateForMethodCall} already removed
   * it). Code that ran earlier, such as a guard of an earlier case, might have reassigned such a
   * part, so it might no longer alias the other parts, and its refinement might be fresh. The call
   * is in a case label or a guard and might have side effects, so every later case regards such a
   * part as not denoting the value that the switch tests (see {@link
   * #selectorPartDenotesSwitchValue}), and its refinement cannot refine a binding variable.
   *
   * <p>Conversely, when the call might change a part that is not stable, this method unrefines the
   * stable parts even if earlier code might have reassigned that part. The store does not record
   * whether earlier code definitely reassigned it, so the part might still alias the stable parts.
   *
   * <p>This method does nothing unless side effects unrefine aliases (see {@link
   * GenericAnnotatedTypeFactory#sideEffectsUnrefineAliases}). It must be called after {@link
   * CFAbstractStore#updateForMethodCall} and before the postconditions of {@code n} refine the
   * store, so that a postcondition of {@code n} still refines a part. Afterward, {@link
   * #shareFreshRefinementsAmongAliases} gives each part the refinements that the postconditions
   * gave another part.
   *
   * <p>If the call is in a guard of a switch that is itself in a guard of another switch, and the
   * two switches test the same object, as in {@code switch (xs) { case List<String> outer when
   * switch (outer) { case List<String> inner when clearOnly(inner) -> ... }}}, then this method
   * unrefines the parts of both switches. If the selector expression is a conditional expression,
   * as in {@code switch (b ? xs : ys)}, then each branch might denote the tested value, and this
   * method unrefines the switch temporary variable if the call might change a branch. If the call
   * might change the tested value through one of its aliases, such as a binding variable, then this
   * method also unrefines each stable branch. If a branch is an assignment, as in {@code switch (b
   * ? xs : (ys = xs))}, then a call that might change {@code xs} also unrefines {@code ys}.
   *
   * @param n a method call
   * @param store the store after {@code n}, or the store for an exceptional successor of {@code n};
   *     this method side-effects it
   * @return lists of aliases that this method unrefined, which are stable and include the binding
   *     variables of type patterns: for each group of switches whose parts overlap, the list of
   *     their aliases. If no part of a switch's selector expression itself, other than one within a
   *     cast, is stable (see {@link #selectorHasStablePart}), the list also includes the switch
   *     temporary variables of that switch, unless the CFG might unbox the selector expression.
   */
  private List<List<JavaExpression>> unrefineSwitchSelectorAliases(
      MethodInvocationNode n, S store) {
    List<List<JavaExpression>> result = new ArrayList<>();
    if (!analysis.atypeFactory.sideEffectsUnrefineAliases) {
      return result;
    }
    MethodInvocationTree invocationTree = n.getTree();
    if (invocationTree == null) {
      return result;
    }
    ExecutableElement method = n.getTarget().getMethod();
    if (analysis.atypeFactory.isSideEffectFree(method)) {
      return result;
    }
    if (analysis.getSideEffectsOnlyExpressions(n) == null) {
      // The call unrefines every local variable whose value it might change, so it leaves no stale
      // refinement of a part.  A method that is annotated as @DoesNotUnrefineReceiver keeps the
      // refinement of its receiver, but that refinement remains valid.
      return result;
    }
    return unrefineSwitchSelectorAliases(
        invocationTree,
        // An unknown expression, such as a switch expression that yields `xs`, might evaluate to an
        // object that the call changes.
        part -> part instanceof Unknown || store.isSideEffectedByMethodCall(n, part),
        store);
  }

  /**
   * Like {@link #unrefineSwitchSelectorAliases(MethodInvocationNode, CFAbstractStore)}, but for an
   * object creation. A constructor that is not side-effect-free might change the value that any
   * enclosing switch tests, such as by calling {@code clear()} on an argument that aliases it.
   * {@link CFAbstractStore#updateForObjectCreation} does not account for such aliases if the
   * constructor is annotated as {@code @SideEffectsOnly}. This method conservatively ignores that
   * annotation: it unrefines the stable parts and the switch temporary variable of every switch
   * whose case label or guard contains {@code n}. If {@code store} is the store after {@code n}
   * returns normally, this method must be called after {@link
   * CFAbstractStore#updateForObjectCreation} and before the postconditions of {@code n} refine the
   * store.
   *
   * @param n an object creation
   * @param store the store after {@code n}, or the store for an exceptional successor of {@code n};
   *     this method side-effects it
   * @return lists of aliases that this method unrefined, which are stable and include the binding
   *     variables of type patterns, and possibly the switch temporary variables: for each group of
   *     switches whose parts overlap, the list of their aliases; see {@link
   *     #unrefineSwitchSelectorAliases(MethodInvocationNode, CFAbstractStore)}
   */
  private List<List<JavaExpression>> unrefineSwitchSelectorAliases(ObjectCreationNode n, S store) {
    if (!analysis.atypeFactory.sideEffectsUnrefineAliases) {
      return new ArrayList<>();
    }
    NewClassTree newClassTree = n.getTree();
    // The initializers of an anonymous class might have side effects, even if the constructor of
    // its superclass does not.
    if (newClassTree.getClassBody() == null
        && analysis.atypeFactory.isSideEffectFree(TreeUtils.elementFromUse(newClassTree))) {
      return new ArrayList<>();
    }
    return unrefineSwitchSelectorAliases(newClassTree, part -> true, store);
  }

  /**
   * Unrefines, in {@code store}, the stable parts of the selector expression and the switch
   * temporary variable of each switch whose case label or guard contains {@code tree}, if {@code
   * tree} might change one of the parts. See {@link
   * #unrefineSwitchSelectorAliases(MethodInvocationNode, CFAbstractStore)}.
   *
   * <p>The parts of a nested switch might alias those of an enclosing switch. For example, in
   * {@code case List<String> outer when (switch (outer) { case List<String> inner when
   * clearOnly(inner) -> ... })}, the call changes {@code inner}, which aliases {@code outer}, which
   * is the binding variable of the enclosing switch's case. So this method also unrefines the parts
   * of each switch that shares an expression with a switch whose parts it unrefines. The same holds
   * if {@code tree} is in a case body, rather than a guard, of the nested switch, except that this
   * method unrefines only those parts of the nested switch that are effectively final. The body
   * might have reassigned any other part, so it might no longer be an alias.
   *
   * @param tree a method call or an object creation
   * @param mightChange returns true if evaluating {@code tree} might change the value of a part
   * @param store the store after {@code tree}, or the store for an exceptional successor of {@code
   *     tree}; this method side-effects it
   * @return lists of aliases that this method unrefined, which are stable and include the binding
   *     variables of type patterns, and possibly the switch temporary variables: for each group of
   *     switches whose parts overlap, the list of their aliases; see {@link
   *     #unrefineSwitchSelectorAliases(MethodInvocationNode, CFAbstractStore)}
   */
  private List<List<JavaExpression>> unrefineSwitchSelectorAliases(
      ExpressionTree tree, Predicate<JavaExpression> mightChange, S store) {
    List<List<JavaExpression>> result = new ArrayList<>();
    TreePath path = analysis.atypeFactory.getPath(tree);
    if (path == null) {
      return result;
    }
    // The alias groups of the switches in whose cases `tree` is, innermost first.
    List<SelectorAliasGroup> groups = new ArrayList<>();
    Tree child = tree;
    for (TreePath parentPath = path.getParentPath();
        parentPath != null;
        child = parentPath.getLeaf(), parentPath = parentPath.getParentPath()) {
      Tree parent = parentPath.getLeaf();
      if (parent instanceof LambdaExpressionTree
          || parent instanceof MethodTree
          || parent instanceof ClassTree) {
        // A call within a lambda or a class does not run where the enclosing code runs.
        break;
      }
      if (!(parent instanceof CaseTree caseTree)) {
        continue;
      }
      List<? extends StatementTree> statements = caseTree.getStatements();
      @SuppressWarnings("interning:not.interned") // comparing trees by identity
      boolean inBody =
          child == caseTree.getBody() || (statements != null && statements.contains(child));
      TreePath switchPath = parentPath.getParentPath();
      if (switchPath == null) {
        break;
      }
      List<JavaExpression> parts = new ArrayList<>();
      // For each branch of a conditional selector expression, the expressions that denote the
      // tested value if the selector expression evaluates to that branch, such as `xs` and `ys` in
      // `switch (b ? xs : ys)`.  A call that might change one of them might change the tested
      // value.  But they need not denote the tested value, so they are not parts:  their
      // refinements are not shared with other expressions, and this method unrefines those of a
      // branch only if the call might change the tested value when it is the value of that branch.
      // A selector expression that is not conditional has one branch, whose aliases are all parts.
      List<List<JavaExpression>> branches = Collections.singletonList(Collections.emptyList());
      ExpressionTree selector = TreeUtils.switchSelector(switchPath.getLeaf());
      boolean selectorHasStablePart = selectorHasStablePart(selector);
      JavaExpression reassignedPart = null;
      while (true) {
        selector = TreeUtils.withoutParens(selector);
        if (selector instanceof AssignmentTree assignment) {
          parts.add(JavaExpression.fromTree(assignment.getVariable()));
          selector = assignment.getExpression();
        } else if (isReferenceCast(selector)) {
          // A reference cast does not change the value, so its operand is another alias of it.
          selector = ((TypeCastTree) selector).getExpression();
        } else if (selector instanceof ConditionalExpressionTree) {
          // Do not add `selector` itself to `parts`:  its JavaExpression is Unknown, which would be
          // regarded as an alias of every object.  Its branches represent it.
          branches = getBranchAliases(selector);
          break;
        } else {
          JavaExpression rhs = JavaExpression.fromTree(selector);
          // If `rhs` is also an assignment target, as in `switch (x = x)`, then it still denotes
          // the tested value.
          if (!parts.contains(rhs) && selectorMightReassign(caseTree, rhs)) {
            reassignedPart = rhs;
          }
          parts.add(rhs);
          break;
        }
      }
      // The binding variable of a type pattern of this case, such as `first` in `case List<String>
      // first when clearOnly(first)`, is another alias of the tested value.
      for (JavaExpression bindingVar : getCaseBindingVariables(caseTree)) {
        if (!parts.contains(bindingVar)) {
          parts.add(bindingVar);
        }
      }
      groups.add(
          new SelectorAliasGroup(
              caseTree, inBody, parts, reassignedPart, branches, selectorHasStablePart));
    }
    if (groups.stream().allMatch(SelectorAliasGroup::inBody)) {
      // No case's labels or guard run after a case body.
      return result;
    }

    // The index of the outermost group whose switch might evaluate a label or a guard after the
    // call.  The groups after it matter only to later code in a case body, which this method does
    // not handle.
    int outermostGuardIndex = groups.size() - 1;
    while (groups.get(outermostGuardIndex).inBody()) {
      outermostGuardIndex--;
    }

    // For each element of `groups`, the aliases for each of its branches.
    List<List<BranchAliases>> aliasesByGroup = new ArrayList<>(groups.size());
    for (SelectorAliasGroup group : groups) {
      List<BranchAliases> groupAliases = new ArrayList<>(group.branches().size());
      for (List<JavaExpression> branch : group.branches()) {
        List<JavaExpression> aliases = new ArrayList<>(group.parts());
        aliases.addAll(branch);
        groupAliases.add(new BranchAliases(aliases, aliases.stream().anyMatch(mightChange)));
      }
      aliasesByGroup.add(groupAliases);
    }
    List<TypeElement> instanceClasses = getClassesOfCurrentAndEnclosingInstances(path);

    for (int i = 0; i <= outermostGuardIndex; i++) {
      SelectorAliasGroup group = groups.get(i);
      List<List<BranchAliases>> otherGroups = new ArrayList<>(aliasesByGroup);
      otherGroups.remove(i);
      // If the call might change the tested value through one of the parts, such as the binding
      // variable, then it might change every branch.  But if the call changes only one branch, such
      // as `xs` in `switch (b ? xs : ys)`, then the other branches do not alias it.
      boolean affected = false;
      for (int j = 0; j < group.branches().size(); j++) {
        if (!mightChangeBranch(aliasesByGroup.get(i).get(j), otherGroups)) {
          continue;
        }
        affected = true;
        if (!group.inBody()) {
          // Do not add the branch's aliases to `stableParts`, because they might not denote the
          // tested value, so they must not share refinements with the parts.
          for (JavaExpression alias : group.branches().get(j)) {
            if (isStableSelectorPart(alias)) {
              store.clearValue(alias);
            }
          }
        }
      }
      if (!affected) {
        continue;
      }
      List<JavaExpression> stableParts = new ArrayList<>(group.parts().size());
      for (JavaExpression part : group.parts()) {
        // If the call is in the body of a case, then the body might have reassigned a part, so the
        // part might no longer be an alias of the others, unless it is effectively final.
        if (isStableSelectorPart(part)
            && (!group.inBody() || isEffectivelyFinalLocalVariable(part))) {
          store.clearValue(part);
          // A part such as `x.next` in `switch (x = (saved = x.next))` might denote a different
          // value than the tested one, so it must not share refinements with the other parts.
          // Neither must a part such as `this` or `Outer.this`, if JavaExpression.equals and the
          // store do not distinguish it from a reference to a different object.
          if (!part.equals(group.reassignedPart())
              && !isAmbiguousInstanceReference(part, instanceClasses)) {
            stableParts.add(part);
          }
        }
      }
      // Merge the stable parts with those of each overlapping affected group, so that
      // shareFreshRefinementsAmongAliases shares refinements among all the aliases.  Each stable
      // part of either group denotes the same object.
      for (Iterator<List<JavaExpression>> itor = result.iterator(); itor.hasNext(); ) {
        List<JavaExpression> other = itor.next();
        if (!Collections.disjoint(other, stableParts)) {
          for (JavaExpression part : other) {
            if (!stableParts.contains(part)) {
              stableParts.add(part);
            }
          }
          itor.remove();
        }
      }
      result.add(stableParts);
      if (group.inBody()) {
        // No labels or guard of this switch run after the call, so nothing uses the switch
        // temporary variable.  The parts carry the refinements to and from the enclosing switches.
        continue;
      }
      // The switch temporary variable is another alias of the tested value, so its refinement
      // might be stale as well.  Clearing it also lets computeMatchedValue use the fresh
      // refinements that the postconditions of `tree` give the parts, instead of combining them
      // with an older value of the temporary variable.
      for (JavaExpression switchTemp : getSwitchTemporaryVariables(group.caseTree())) {
        store.clearValue(switchTemp);
        // Unlike a method call in the selector expression, the temporary variable still denotes the
        // tested value.  If no part of the selector expression can carry a fresh refinement to a
        // later case, then the temporary variable must carry it, so it gets the fresh refinements
        // that the postconditions of `tree` give its aliases.  For example, in `switch (fresh())`
        // with a guard `ensureOnly(first)`, a postcondition about the binding variable `first`
        // refines the temporary variable, which refines the next case's binding variable.
        // Otherwise, a stable part carries the refinement, and a value for the temporary variable
        // could make computeMatchedValue compute a least upper bound, which can lose a more
        // specific declared type of that part.
        // Also, if the CFG might unbox the selector expression, then leave the temporary variable
        // cleared:  a value for it would let getTestedReferenceValue use the value that the
        // original reference had before the call, which might be stale.
        if (!group.selectorHasStablePart()
            && TypeKindUtils.primitiveOrBoxedToTypeKind(switchTemp.getType()) == null) {
          stableParts.add(switchTemp);
        }
      }
    }
    return result;
  }

  /**
   * Returns true if a call might change the value that a switch tests, supposing that the switch's
   * selector expression evaluates to the branch that {@code start} describes.
   *
   * <p>The call might change an alias directly, or it might change an expression that another
   * switch makes an alias of it. For example, in {@code switch (xs) { case List<String> outer when
   * switch (outer) { case List<String> inner when clearOnly(inner) -> ...}}}, the call changes
   * {@code inner}, which is the same object as {@code outer} and thus as {@code xs}. This method
   * follows such chains of aliases through any number of switches.
   *
   * <p>A selector expression evaluates to just one of its branches, so a chain must not use two
   * branches of the same switch. For example, in {@code switch (b ? xs : ys) { case List<String>
   * outer when switch (outer) { case List<String> inner when clearOnly(xs) -> ...}}}, the call
   * changes {@code outer} only if {@code outer} is {@code xs}, which is no evidence that the call
   * changes {@code ys}. This method enforces that by choosing one branch of each conditional
   * selector expression that a chain reaches, and trying each choice. Its running time is
   * exponential only in the number of such selector expressions, not in the number of switches.
   *
   * <p>The groups' switches are nested. If two switches share an unstable expression, such as a
   * non-final field, then the expression might have evaluated to the same object in both. The store
   * cannot tell whether it did, because code between the two evaluations might have reassigned the
   * field, so this method conservatively assumes that it did.
   *
   * <p>The result is also conservative if the call is in the body of a case. If the body reassigned
   * the binding variable before the call, then a call that changes the binding variable does not
   * change the tested value, but this method assumes that it does.
   *
   * @param start a branch of a switch's selector expression
   * @param otherGroups for each other switch in whose cases the call is, the branches to which its
   *     selector expression might evaluate; this method does not side-effect it
   * @return true if the call might change the tested value, if it is the value of {@code start}
   */
  private static boolean mightChangeBranch(
      BranchAliases start, List<List<BranchAliases>> otherGroups) {
    if (start.mightChange()) {
      return true;
    }
    if (otherGroups.stream().flatMap(List::stream).noneMatch(BranchAliases::mightChange)) {
      return false;
    }

    // Add the aliases from every connected group that has just one branch.
    List<JavaExpression> aliases = new ArrayList<>(start.aliases());
    List<List<BranchAliases>> remaining = new ArrayList<>(otherGroups);
    boolean addedAliases;
    do {
      addedAliases = false;
      for (Iterator<List<BranchAliases>> itor = remaining.iterator(); itor.hasNext(); ) {
        List<BranchAliases> branches = itor.next();
        if (branches.size() != 1 || Collections.disjoint(branches.get(0).aliases(), aliases)) {
          continue;
        }
        if (branches.get(0).mightChange()) {
          return true;
        }
        aliases.addAll(branches.get(0).aliases());
        itor.remove();
        addedAliases = true;
      }
    } while (addedAliases);

    // Try each branch of a connected group that has multiple branches.  A branch that is not yet
    // connected remains in `remaining`, because another group might connect it.
    for (int i = 0; i < remaining.size(); i++) {
      List<BranchAliases> branches = remaining.get(i);
      if (branches.stream().allMatch(b -> Collections.disjoint(b.aliases(), aliases))) {
        continue;
      }
      BranchAliases current = new BranchAliases(aliases, false);
      for (BranchAliases branch : branches) {
        remaining.set(i, Collections.singletonList(branch));
        if (mightChangeBranch(current, remaining)) {
          return true;
        }
      }
      // The recursive calls tried every choice for the other groups.
      return false;
    }
    return false;
  }

  /**
   * The expressions that denote the value that a switch tests, if its selector expression evaluates
   * to a given branch.
   *
   * @param aliases the {@link SelectorAliasGroup#parts} of the switch and the expressions in one
   *     element of its {@link SelectorAliasGroup#branches}
   * @param mightChange true if the call being analyzed might directly change one of {@code aliases}
   */
  private record BranchAliases(List<JavaExpression> aliases, boolean mightChange) {}

  /**
   * Returns the class of {@code this} at {@code path}, followed by the classes of its enclosing
   * instances, innermost first.
   *
   * @param path a path to a tree within a class
   * @return the classes of the current instance and of its enclosing instances; empty if {@code
   *     path} is not within a class
   */
  private static List<TypeElement> getClassesOfCurrentAndEnclosingInstances(TreePath path) {
    List<TypeElement> result = new ArrayList<>();
    ClassTree classTree = TreePathUtil.enclosingClass(path);
    Element element = classTree == null ? null : TreeUtils.elementFromDeclaration(classTree);
    while (element != null) {
      if (element instanceof TypeElement typeElement) {
        result.add(typeElement);
      }
      if (ElementUtils.isStatic(element)) {
        // Nothing within a static declaration has an instance of an enclosing class.
        break;
      }
      element = element.getEnclosingElement();
    }
    return result;
  }

  /**
   * Returns true if {@code expr} refers to the current instance or an enclosing instance, and an
   * equal {@link JavaExpression} might denote a different object. All {@link ThisReference}s are
   * equal, and the store has one value for all of them. So, within an inner class, {@code this} and
   * {@code Outer.this} are ambiguous. If {@code Inner} extends its enclosing class {@code Outer},
   * which declares a field {@code f}, then {@code this.f} and {@code Outer.this.f} are ambiguous.
   * If only one of the classes has the field, then an access of the field is not ambiguous.
   *
   * @param expr an expression
   * @param instanceClasses the classes of the current instance and of its enclosing instances
   * @return true if an expression that equals {@code expr} might denote a different object
   */
  private boolean isAmbiguousInstanceReference(
      JavaExpression expr, List<TypeElement> instanceClasses) {
    if (instanceClasses.size() < 2) {
      return false;
    }
    if (expr instanceof FieldAccess fieldAccess) {
      if (fieldAccess.isStatic()) {
        return false;
      }
      JavaExpression receiver = fieldAccess.getReceiver();
      if (!(receiver instanceof ThisReference || receiver instanceof SuperReference)) {
        return isAmbiguousInstanceReference(receiver, instanceClasses);
      }
      TypeElement declaringClass = ElementUtils.enclosingTypeElement(fieldAccess.getField());
      if (declaringClass == null) {
        return true;
      }
      int classesWithField = 0;
      for (TypeElement instanceClass : instanceClasses) {
        if (TypesUtils.isErasedSubtype(
            instanceClass.asType(), declaringClass.asType(), analysis.getTypes())) {
          classesWithField++;
        }
      }
      return classesWithField > 1;
    }
    return expr.containsOfClass(ThisReference.class) || expr.containsOfClass(SuperReference.class);
  }

  /**
   * Returns true if {@code expr} is a local variable or a formal parameter that is final or
   * effectively final, so no code reassigns it.
   *
   * @param expr an expression
   * @return true if {@code expr} is an effectively final local variable or formal parameter
   */
  private static boolean isEffectivelyFinalLocalVariable(JavaExpression expr) {
    return expr instanceof LocalVariable localVariable
        && ElementUtils.isEffectivelyFinal(localVariable.getElement());
  }

  /**
   * Returns true if {@code tree} is a cast from a reference type to a reference type. Such a cast
   * does not change the value, so its operand is an alias of it.
   *
   * @param tree an expression
   * @return true if {@code tree} is a reference cast
   */
  private static boolean isReferenceCast(ExpressionTree tree) {
    return tree instanceof TypeCastTree cast
        && !TreeUtils.typeOf(cast).getKind().isPrimitive()
        && !TreeUtils.typeOf(cast.getExpression()).getKind().isPrimitive();
  }

  /**
   * Returns, for each branch to which {@code tree} might evaluate, the expressions that denote the
   * value of {@code tree} if it evaluates to that branch. This method decomposes assignments,
   * reference casts, and conditional expressions. For example, for {@code b ? (s = xs) : ys}, it
   * returns {@code [[xs, s], [ys]]}, and for {@code s = (b ? xs : ys)}, it returns {@code [[xs, s],
   * [ys, s]]}. It represents any other expression by itself, which is {@link Unknown} if {@link
   * JavaExpression} cannot represent it.
   *
   * @param tree an expression
   * @return the aliases of the value of {@code tree}, for each branch of {@code tree}
   */
  private static List<List<JavaExpression>> getBranchAliases(ExpressionTree tree) {
    ExpressionTree expr = TreeUtils.withoutParens(tree);
    if (expr instanceof AssignmentTree assignment) {
      List<List<JavaExpression>> result = getBranchAliases(assignment.getExpression());
      JavaExpression variable = JavaExpression.fromTree(assignment.getVariable());
      for (List<JavaExpression> branch : result) {
        branch.add(variable);
      }
      return result;
    } else if (isReferenceCast(expr)) {
      return getBranchAliases(((TypeCastTree) expr).getExpression());
    } else if (expr instanceof ConditionalExpressionTree conditional) {
      List<List<JavaExpression>> result = getBranchAliases(conditional.getTrueExpression());
      result.addAll(getBranchAliases(conditional.getFalseExpression()));
      return result;
    } else {
      List<JavaExpression> branch = new ArrayList<>(2);
      branch.add(JavaExpression.fromTree(expr));
      List<List<JavaExpression>> result = new ArrayList<>(2);
      result.add(branch);
      return result;
    }
  }

  /**
   * If {@code node} is an object creation in a case label or a guard of a switch, removes from
   * {@code store}, the store for an exceptional successor of {@code node}, the refinements of the
   * switch selector aliases that the constructor might have made stale before it threw the
   * exception. See {@link #unrefineSwitchSelectorAliases(ObjectCreationNode, CFAbstractStore)}. The
   * store for the normal successor already lacks them. This method does nothing for a method call,
   * because {@link #visitMethodInvocation} creates the stores for its exceptional successors.
   *
   * @param node a node
   * @param store the store for an exceptional successor of {@code node}; side-effected by this
   *     method
   */
  /*package-private*/ void unrefineSwitchSelectorAliasesForException(Node node, S store) {
    if (node instanceof ObjectCreationNode creation) {
      unrefineSwitchSelectorAliases(creation, store);
    }
  }

  /**
   * The expressions that might denote the value that a switch tests, for a case of the switch.
   *
   * @param caseTree the case of the switch
   * @param inBody true if the call being analyzed is in the body of {@code caseTree}, false if it
   *     is in a label or the guard
   * @param parts the expressions that denote the value that the switch tests: the parts of the
   *     selector expression and the binding variables of the type patterns of {@code caseTree}
   * @param reassignedPart the element of {@code parts} that might no longer denote the value that
   *     the switch tests, because the selector expression assigns a variable that it names, such as
   *     {@code x.next} in {@code switch (x = (saved = x.next))}; null if there is none
   * @param branches for each branch of the selector expression, the expressions, other than {@code
   *     parts}, that denote the value that the switch tests if the selector expression evaluates to
   *     that branch. For example, for {@code switch (b ? xs : (ys = xs))}, it is {@code [[xs], [xs,
   *     ys]]}. It is never empty: if the selector expression is not a conditional expression, it
   *     contains one empty list.
   * @param selectorHasStablePart true if some part of the selector expression itself, other than
   *     one within a cast, is stable, so it can carry a refinement to a later case; see {@link
   *     CFAbstractTransfer#selectorHasStablePart}
   */
  private record SelectorAliasGroup(
      CaseTree caseTree,
      boolean inBody,
      List<JavaExpression> parts,
      @Nullable JavaExpression reassignedPart,
      List<List<JavaExpression>> branches,
      boolean selectorHasStablePart) {}

  /**
   * Returns true if the selector expression of the switch that contains {@code caseTree} might
   * assign a variable that {@code expr} names. Then {@code expr} might denote a different value
   * after the switch evaluates the selector expression. For example, this method returns true for
   * {@code x.next} in {@code switch (x = (saved = x.next))}.
   *
   * @param caseTree a case of a switch
   * @param expr the final right-hand side of the switch selector expression
   * @return true if the selector expression might assign a variable that {@code expr} names
   */
  private boolean selectorMightReassign(CaseTree caseTree, JavaExpression expr) {
    Set<Node> nodes = analysis.getNodesForTree(caseTree);
    if (nodes == null) {
      return false;
    }
    DependentTypesHelper dependentTypesHelper = analysis.getTypeFactory().getDependentTypesHelper();
    for (Node node : nodes) {
      if (node instanceof CaseNode caseNode
          && dependentTypesHelper.mightNameVariableAssignedIn(
              expr.toString(), caseNode.getSwitchOperand().getExpression())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if a part of the switch selector expression {@code selector} is stable (see {@link
   * #isStableSelectorPart}), so {@link #computeMatchedValue} can use its value at a later case. The
   * parts are those that {@link #splitAssignments} returns. This method does not treat the operand
   * of a cast, such as {@code xs} in {@code switch ((List<String>) xs)}, as a part, because {@link
   * #computeMatchedValue} uses its value only if the switch temporary variable has no value.
   *
   * @param selector a switch selector expression
   * @return true if a part of {@code selector} is stable
   */
  private static boolean selectorHasStablePart(ExpressionTree selector) {
    selector = TreeUtils.withoutParens(selector);
    while (selector instanceof AssignmentTree assignment) {
      if (isStableSelectorPart(JavaExpression.fromTree(assignment.getVariable()))) {
        return true;
      }
      selector = TreeUtils.withoutParens(assignment.getExpression());
    }
    return isStableSelectorPart(JavaExpression.fromTree(selector));
  }

  /**
   * Returns the switch temporary variables, to which the CFG assigns the selector expression of the
   * switch that contains {@code caseTree}. There is more than one if the CFG contains more than one
   * copy of the switch, as it does for a switch in a {@code finally} block. Each copy has its own
   * switch temporary variable.
   *
   * @param caseTree a case of a switch
   * @return the switch temporary variables, one for each copy of {@code caseTree} in the CFG; empty
   *     if the CFG has no case node for {@code caseTree}
   */
  private List<JavaExpression> getSwitchTemporaryVariables(CaseTree caseTree) {
    Set<Node> nodes = analysis.getNodesForTree(caseTree);
    if (nodes == null) {
      return Collections.emptyList();
    }
    List<JavaExpression> result = new ArrayList<>(nodes.size());
    for (Node node : nodes) {
      if (node instanceof CaseNode caseNode) {
        result.add(JavaExpression.fromNode(caseNode.getSwitchOperand().getTarget()));
      }
    }
    return result;
  }

  /**
   * Returns the binding variables of the type patterns of {@code caseTree}, such as {@code s} in
   * {@code case String s}. Each one is an alias of the value that the switch tests. A variable that
   * a record pattern binds, such as {@code c} in {@code case R(var c)}, is not included.
   *
   * @param caseTree a case of a switch
   * @return the binding variables of the type patterns of {@code caseTree}, without duplicates
   */
  private List<JavaExpression> getCaseBindingVariables(CaseTree caseTree) {
    Set<Node> nodes = analysis.getNodesForTree(caseTree);
    if (nodes == null) {
      return Collections.emptyList();
    }
    List<JavaExpression> result = new ArrayList<>(1);
    for (Node node : nodes) {
      if (node instanceof CaseNode caseNode) {
        for (Node caseOperand : caseNode.getCaseOperands()) {
          if (isCaseLabelBindingVariable(caseOperand)) {
            JavaExpression bindingVar = JavaExpression.fromNode(caseOperand);
            if (!result.contains(bindingVar)) {
              result.add(bindingVar);
            }
          }
        }
      }
    }
    return result;
  }

  /**
   * Returns true if {@code part}, a part of a switch selector expression (see {@link
   * #splitAssignments}), still aliases the other stable parts after code in a case label or a
   * guard, and the store can hold a refinement of it. A local variable is stable, but a field or a
   * method call is not: code might reassign a field, and a method call might read mutable state
   * that code changed. This is consistent with {@link #selectorPartDenotesSwitchValue}.
   *
   * @param part a part of a switch selector expression
   * @return true if {@code part} is stable
   */
  private static boolean isStableSelectorPart(JavaExpression part) {
    return !part.isAssignableByOtherCode()
        && !part.containsOfClass(MethodCall.class)
        && CFAbstractStore.canInsertJavaExpression(part);
  }

  /**
   * Gives each part of a switch selector expression the refinements that a method call's
   * postconditions gave another part, after {@link #unrefineSwitchSelectorAliases} unrefined all
   * the stable parts. That method cleared every such part, so its value in {@code store} comes from
   * a postcondition of the call and describes the current state of the value that the parts alias.
   * For example, in {@code switch (saved = xs)}, a guard {@code ensureOnly(xs)}, where {@code
   * ensureOnly} is annotated as {@code @SideEffectsOnly("#1")} and {@code @EnsuresNonEmpty("#1")},
   * refines {@code xs}, so this method refines {@code saved} as well. Otherwise, {@link
   * #computeMatchedValue} would combine the refinement of {@code xs} with the unrefined value of
   * {@code saved} by least upper bound and lose it. This method inserts the annotations of each
   * part's value, not the value itself, because the parts might have different types.
   *
   * <p>This method uses and refines only stable parts (see {@link #isStableSelectorPart}), such as
   * local variables, because only they still alias one another after the call. The switch temporary
   * variable is among them if no part of the selector expression, other than one within a cast, is
   * stable, unless the CFG might unbox the selector expression. For example, in {@code switch
   * (fresh())}, a guard {@code ensureOnly(first)} refines only the binding variable {@code first},
   * so this method refines the switch temporary variable, whose value {@link #computeMatchedValue}
   * uses at a later case.
   *
   * @param clearedParts lists of aliases, which {@link #unrefineSwitchSelectorAliases} returned:
   *     for each group of switches whose parts overlap, the stable parts of their selector
   *     expressions, their binding variables, and possibly their switch temporary variables; the
   *     lists are disjoint
   * @param store the store after the call and its postconditions, which this method side-effects
   */
  private void shareFreshRefinementsAmongAliases(List<List<JavaExpression>> clearedParts, S store) {
    for (List<JavaExpression> stableParts : clearedParts) {
      if (stableParts.size() < 2) {
        continue;
      }
      List<AnnotationMirrorSet> freshAnnos = new ArrayList<>(stableParts.size());
      for (JavaExpression part : stableParts) {
        V partValue = store.getValue(part);
        freshAnnos.add(
            partValue == null ? AnnotationMirrorSet.emptySet() : partValue.getAnnotations());
      }
      for (int i = 0; i < stableParts.size(); i++) {
        for (int j = 0; j < stableParts.size(); j++) {
          if (i != j) {
            for (AnnotationMirror anno : freshAnnos.get(j)) {
              store.insertValue(stableParts.get(i), anno);
            }
          }
        }
      }
    }
  }

  @Override
  public TransferResult<V, S> visitDeconstructorPattern(
      DeconstructorPatternNode n, TransferInput<V, S> in) {
    Tree recordPattern = n.getTree();
    assert recordPattern != null : "@AssumeAssertion(nullness): a pattern node has a tree";
    List<AnnotatedTypeMirror> componentTypes =
        analysis.atypeFactory.getRecordPatternComponentTypes(recordPattern);
    // If `in` has a then-store and an else-store, each call to `in.getRegularStore()` returns a
    // new store, so call it just once and return a result that contains that store.
    S store = in.getRegularStore();
    List<Node> nestedPatterns = n.getNestedPatterns();
    for (int i = 0; i < nestedPatterns.size(); i++) {
      if (nestedPatterns.get(i) instanceof LocalVariableNode bindingVar) {
        JavaExpression bindingExpr = JavaExpression.fromNode(bindingVar);
        AnnotatedTypeMirror componentType = componentTypes.get(i);
        if (componentType.getKind() == TypeKind.TYPEVAR
            && componentType.getPrimaryAnnotations().isEmpty()
            && analysis
                .getTypes()
                .isSameType(bindingExpr.getType(), componentType.getUnderlyingType())) {
          // The record component's type is a type variable without primary qualifiers, such as
          // `T` in `Box<T>(var x)` within `record Box<T>`.  Its effective qualifiers are those of
          // its upper bound, so refining the binding variable by them would lose the lower bound.
          // Give the binding variable the component's type instead.
          V componentValue = analysis.createAbstractValue(componentType);
          if (componentValue != null) {
            store.insertValue(bindingExpr, componentValue);
            continue;
          }
        }
        refineBindingVariable(store, bindingExpr, componentType.getAnnotations());
      }
    }
    return new RegularTransferResult<>(finishValue(null, store), store);
  }

  @Override
  public TransferResult<V, S> visitAnyPattern(AnyPatternNode n, TransferInput<V, S> in) {
    // This is an unnamed variable, so ignored it.
    V value = null;
    return createTransferResult(value, in);
  }

  @Override
  public TransferResult<V, S> visitInstanceOf(InstanceOfNode node, TransferInput<V, S> in) {
    TransferResult<V, S> result = super.visitInstanceOf(node, in);
    // If `in` has a then-store and an else-store, they describe the operand, such as a method call
    // with a conditional postcondition, not this instanceof, so this method merges them.  In that
    // case, each call to `in.getRegularStore()` returns a new store, so call it just once.
    S store = in.getRegularStore();
    // Non-null if a record accessor might have side effects.  These stores, for a MatchException,
    // contain the effect of the accessor calls but not the facts implied by a successful match.
    Map<TypeMirror, S> exceptionalStores = null;
    if (recordPatternMightHaveSideEffects(node.getPatternNode())) {
      // Matching a record pattern invokes record accessors, which the CFG does not represent.  The
      // accessors run only if the operand has the record type, but the else store also reflects
      // their effect, because a nested pattern can fail to match after they run.
      store.updateForUnknownSideEffect();
      exceptionalStores = makeExceptionalStores(node, store);
    }
    // This method refines only the variable of a top-level binding pattern by the expression's
    // type.  The binding variables of a deconstruction (record) pattern hold record components, not
    // the value that `node` tests, so their types can be unrelated to the expression's type;
    // `visitDeconstructorPattern` refines them instead.
    LocalVariableNode bindingVar = node.getBindingPatternVariable();

    if (bindingVar == null) {
      // Without a binding variable, only a qualifier written on the reference type can refine the
      // expression.  For a qualified parameterized type such as "java.util.@A List<?>", the
      // annotation is within the ParameterizedTypeTree.
      Tree refTypeTree = node.getTree().getType();
      Tree unparameterizedRefTypeTree =
          refTypeTree instanceof ParameterizedTypeTree parameterizedTypeTree
              ? parameterizedTypeTree.getType()
              : refTypeTree;
      if (!(unparameterizedRefTypeTree instanceof AnnotatedTypeTree)) {
        return new RegularTransferResult<>(result.getResultValue(), store, exceptionalStores);
      }
    }

    AnnotatedTypeMirror expType =
        analysis.atypeFactory.getAnnotatedType(node.getTree().getExpression());
    // The annotations to which the binding variable is refined.
    AnnotationMirrorSet bindingVarAnnos =
        bindingVar == null
            ? AnnotationMirrorSet.emptySet()
            : analysis.atypeFactory.getBindingVariableRefinement(
                (VariableTree) bindingVar.getTree(), expType);
    // The annotations to which the expression is refined.
    AnnotationMirrorSet expAnnos =
        analysis.atypeFactory.getInstanceOfRefinement(node.getTree(), expType);
    if (bindingVarAnnos.isEmpty() && expAnnos.isEmpty()) {
      return new RegularTransferResult<>(result.getResultValue(), store, exceptionalStores);
    }

    // The facts below hold only when the instanceof is true.
    S thenStore = store;
    S elseStore = store.copy();
    if (bindingVar != null && !bindingVarAnnos.isEmpty()) {
      refineBindingVariable(thenStore, JavaExpression.fromNode(bindingVar), bindingVarAnnos);
    }
    if (!expAnnos.isEmpty() && !instanceOfPatternMightChangeOperand(node)) {
      JavaExpression expr = JavaExpression.fromNode(node.getOperand());
      for (AnnotationMirror anno : expAnnos) {
        thenStore.insertOrRefine(expr, anno);
      }
    }
    return new ConditionalTransferResult<>(
        result.getResultValue(), thenStore, elseStore, exceptionalStores);
  }

  /**
   * Returns true if matching the pattern of {@code node} might change the abstract value of its
   * operand expression after the operand is evaluated. That is the case if the pattern invokes a
   * record accessor that is not side-effect-free and the operand is an expression that the accessor
   * might change, such as a field that it might reassign. Then a fact that a successful match
   * establishes about the value that {@code node} tested, such as that it is non-null, does not
   * necessarily hold for the operand expression after the match. An accessor cannot reassign a
   * local variable, so this method returns false for one, unless the type system's refinements also
   * depend on the state of the referenced object (see {@link
   * GenericAnnotatedTypeFactory#sideEffectsUnrefineAliases}).
   *
   * @param node an instanceof node
   * @return true if matching the pattern of {@code node} might change the abstract value of its
   *     operand expression
   */
  protected boolean instanceOfPatternMightChangeOperand(InstanceOfNode node) {
    if (!recordPatternMightHaveSideEffects(node.getPatternNode())) {
      return false;
    }
    JavaExpression operand = JavaExpression.fromNode(node.getOperand());
    // A method call might read state that the accessor changes, even if its receiver and arguments
    // are unassignable.
    return operand.containsOfClass(MethodCall.class) || mightBeChangedByOtherCode(operand);
  }

  /**
   * Returns true if matching {@code pattern} might invoke a record accessor that is not
   * side-effect-free. A record pattern, such as {@code R(var x)}, invokes the accessor of each
   * component of the record, and a nested record pattern invokes the accessors of its record.
   *
   * @param pattern a pattern, or null
   * @return true if matching {@code pattern} might invoke a record accessor that is not
   *     side-effect-free
   */
  private boolean recordPatternMightHaveSideEffects(@Nullable Node pattern) {
    if (!(pattern instanceof DeconstructorPatternNode recordPattern)) {
      return false;
    }
    TypeElement recordElt = TypesUtils.getTypeElement(recordPattern.getType());
    if (recordElt == null) {
      // Conservatively assume that an accessor of an unknown record might have side effects.
      return true;
    }
    for (RecordComponentElement component : recordElt.getRecordComponents()) {
      ExecutableElement accessor = component.getAccessor();
      if (accessor == null || !analysis.atypeFactory.isSideEffectFree(accessor)) {
        return true;
      }
    }
    for (Node nested : recordPattern.getNestedPatterns()) {
      if (recordPatternMightHaveSideEffects(nested)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if whole-program inference should be performed. If the tree is in the scope of
   * a @SuppressWarnings, then this method returns false.
   *
   * @param tree a tree
   * @return true if whole-program inference should be performed on the tree
   */
  protected boolean shouldPerformWholeProgramInference(Tree tree) {
    // Test `infer` first: computing the path is expensive, and it is needed only if WPI is on.
    if (!infer || tree == null) {
      return infer;
    }
    TreePath path = this.analysis.atypeFactory.getPath(tree);
    return !analysis.checker.shouldSuppressWarnings(path, "");
  }

  /**
   * Returns true if whole-program inference should be performed. If the expressionTree or lhsTree
   * is in the scope of a @SuppressWarnings, then this method returns false.
   *
   * @param expressionTree the right-hand side of an assignment
   * @param lhsTree the left-hand side of an assignment
   * @return true if whole-program inference should be performed
   */
  protected boolean shouldPerformWholeProgramInference(Tree expressionTree, Tree lhsTree) {
    // Check that infer is true and the tree isn't in scope of a @SuppressWarnings
    // before calling InternalUtils.symbol(lhs).
    if (!shouldPerformWholeProgramInference(expressionTree)) {
      return false;
    }
    Element elt = TreeUtils.elementFromTree(lhsTree);
    return !analysis.checker.shouldSuppressWarnings(elt, "");
  }

  /**
   * Returns true if whole-program inference should be performed. If the tree or element is in the
   * scope of a @SuppressWarnings, then this method returns false.
   *
   * @param tree a tree
   * @param elt its element
   * @return true if whole-program inference should be performed
   */
  private boolean shouldPerformWholeProgramInference(Tree tree, Element elt) {
    return shouldPerformWholeProgramInference(tree)
        && !analysis.checker.shouldSuppressWarnings(elt, "");
  }

  /**
   * Adds information from the postconditions of a method to the store after an invocation.
   *
   * @param invocationNode a method call or an object creation
   * @param store a store; is side-effected by this method
   * @param executableElement the method or constructor being called
   * @param invocationTree the tree for the method call or the object creation, or null for a method
   *     call that has no tree
   */
  protected void processPostconditions(
      Node invocationNode,
      S store,
      ExecutableElement executableElement,
      @Nullable ExpressionTree invocationTree) {
    ContractsFromMethod contractsUtils = analysis.atypeFactory.getContractsFromMethod();
    Set<Postcondition> postconditions = contractsUtils.getPostconditions(executableElement);
    processPostconditionsAndConditionalPostconditions(
        invocationNode, executableElement, invocationTree, store, store, postconditions);
  }

  /**
   * Adds information from the conditional postconditions of a method to the stores after an
   * invocation.
   *
   * @param invocationNode a method call
   * @param methodElement the method being called
   * @param invocationTree the tree for the method call, or null if the call has no tree
   * @param thenStore the "then" store; is side-effected by this method
   * @param elseStore the "else" store; is side-effected by this method
   */
  protected void processConditionalPostconditions(
      MethodInvocationNode invocationNode,
      ExecutableElement methodElement,
      @Nullable ExpressionTree invocationTree,
      S thenStore,
      S elseStore) {
    ContractsFromMethod contractsUtils = analysis.atypeFactory.getContractsFromMethod();
    Set<ConditionalPostcondition> conditionalPostconditions =
        contractsUtils.getConditionalPostconditions(methodElement);
    processPostconditionsAndConditionalPostconditions(
        invocationNode,
        methodElement,
        invocationTree,
        thenStore,
        elseStore,
        conditionalPostconditions);
  }

  /**
   * Returns true if a postcondition about {@code expr} should not be added to the store after
   * {@code invocationTree}, because {@code expr} might denote a different object after the
   * invocation than the one that the postcondition describes. For example, in {@code r.b(r = s)}, a
   * postcondition about {@code this} describes the original value of {@code r}, but afterward
   * {@code r} denotes the value of {@code s}.
   *
   * <p>This implementation returns false. Subclasses can override it.
   *
   * @param expr a postcondition's expression, viewpoint-adapted to the call site
   * @param expressionString the postcondition's expression, as written at the declaration of the
   *     invoked method or constructor; it says which parts of {@code expr} come from the receiver
   *     ({@code this}) and from the arguments ({@code #1}, {@code #2}, etc.)
   * @param invocationTree the tree for the method call or for the object creation, or null if the
   *     invocation has no tree
   * @return true if the postcondition about {@code expr} should not be added to the store
   */
  protected boolean postconditionExpressionMightHaveBeenReassigned(
      JavaExpression expr, String expressionString, @Nullable ExpressionTree invocationTree) {
    return false;
  }

  /**
   * Adds information from the postconditions and conditional postconditions of a method to the
   * stores after an invocation.
   *
   * @param invocationNode a method call node or an object creation node
   * @param executableElement the method or constructor whose contracts are {@code postconditions}
   * @param invocationTree the tree for the method call or for the object creation, or null for a
   *     method call that has no tree. It is passed to {@link
   *     #postconditionExpressionMightHaveBeenReassigned}, which a subclass can override to reject a
   *     postcondition whose expression an argument or the receiver reassigns; a subclass might skip
   *     that check if the tree is null. It is also the location of diagnostics; if it is null,
   *     diagnostics are reported at {@code executableElement}.
   * @param thenStore the "then" store; is side-effected by this method
   * @param elseStore the "else" store; is side-effected by this method
   * @param postconditions the postconditions
   */
  private void processPostconditionsAndConditionalPostconditions(
      Node invocationNode,
      ExecutableElement executableElement,
      @Nullable ExpressionTree invocationTree,
      S thenStore,
      S elseStore,
      Set<? extends Contract> postconditions) {

    StringToJavaExpression stringToJavaExpr = null;
    if (invocationNode instanceof MethodInvocationNode min) {
      stringToJavaExpr =
          stringExpr ->
              StringToJavaExpression.atMethodInvocation(stringExpr, min, analysis.checker);
    } else if (invocationNode instanceof ObjectCreationNode ocn) {
      stringToJavaExpr =
          stringExpr ->
              StringToJavaExpression.atConstructorInvocation(
                  stringExpr, ocn.getTree(), analysis.checker);
    } else {
      throw new BugInCF(
          "CFAbstractTransfer.processPostconditionsAndConditionalPostconditions received "
              + invocationNode.getClass().getSimpleName());
    }

    for (Contract p : postconditions) {
      // Viewpoint-adapt to the method use (the call site).
      AnnotationMirror anno =
          p.viewpointAdaptDependentTypeAnnotation(
              analysis.atypeFactory, stringToJavaExpr, /* errorTree= */ null);

      String expressionString = p.expressionString;
      try {
        JavaExpression je = stringToJavaExpr.toJavaExpression(expressionString);

        if (je == null
            || postconditionExpressionMightHaveBeenReassigned(
                je, expressionString, invocationTree)) {
          continue;
        }

        // "insertOrRefine" is called so that the postcondition information is added to any
        // existing information rather than replacing it.  If the called method is not
        // side-effect-free, then the values that might have been changed by the method call
        // are removed from the store before this method is called.
        if (p.kind == Contract.Kind.CONDITIONALPOSTCONDITION) {
          if (((ConditionalPostcondition) p).resultValue) {
            thenStore.insertOrRefinePermitNondeterministic(je, anno);
          } else {
            elseStore.insertOrRefinePermitNondeterministic(je, anno);
          }
        } else {
          thenStore.insertOrRefinePermitNondeterministic(je, anno);
        }
      } catch (JavaExpressionParseException e) {
        // report errors here
        // If the call has no tree, report at the called method.
        Object errorSource = invocationTree != null ? invocationTree : executableElement;
        if (e.isFlowParseError()) {
          Object[] args = new Object[e.args.length + 1];
          args[0] = ElementUtils.getSimpleSignature(executableElement);
          System.arraycopy(e.args, 0, args, 1, e.args.length);
          analysis.checker.reportError(errorSource, "flowexpr.parse.error.postcondition", args);
        } else {
          analysis.checker.report(errorSource, new DiagMessage(e));
        }
      }
    }
  }

  /**
   * A case produces no value, but it might imply some facts about the switch selector expression.
   */
  @Override
  public TransferResult<V, S> visitCase(CaseNode n, TransferInput<V, S> in) {
    S store = in.getRegularStore();
    S thenStoreIn = in.getThenStore();
    S elseStoreIn = in.getElseStore();
    // Non-null if a record accessor might have side effects and the case node has exceptional
    // successors (for a MatchException, for example when an accessor throws an exception).  These
    // stores contain the effect of the accessor calls but not the facts implied by a successful
    // match.
    Map<TypeMirror, S> exceptionalStores = null;
    if (n.labelsMightHaveSideEffects()) {
      // A record accessor that a record pattern of this case invokes might have side effects.  The
      // CFG does not represent the accessor calls, so their effect is applied here, before the
      // facts implied by a successful match (which hold after the accessor calls).  The accessors
      // run only if the selector has the record type, but the else store also reflects their
      // effect, because a nested pattern can fail to match after they run.
      store = applyRecordAccessorSideEffects(store);
      thenStoreIn = applyRecordAccessorSideEffects(thenStoreIn);
      elseStoreIn = applyRecordAccessorSideEffects(elseStoreIn);
      // The accessors might have changed the selector expression, so the store's value for (each
      // part of) the selector expression might be stale.
      store = clearStaleSelectorValues(store, n, true, true);
      thenStoreIn = clearStaleSelectorValues(thenStoreIn, n, true, true);
      elseStoreIn = clearStaleSelectorValues(elseStoreIn, n, true, true);
    }
    if (n.labelsMightHaveSideEffects()
        && n.getBlock() instanceof ExceptionBlock block
        && !block.getExceptionalSuccessors().isEmpty()) {
      exceptionalStores = new LinkedHashMap<>();
      for (TypeMirror exceptionType : block.getExceptionalSuccessors().keySet()) {
        exceptionalStores.put(exceptionType, store.copy());
      }
    }
    TransferResult<V, S> lubResult = null;
    // Case operands are the case constants. For example, A, B and C in case A, B, C:.
    // This method refines the type of the selector expression and the synthetic variable that
    // represents the selector expression to the type of the case constant if it is more
    // precise.  It also refines the binding variable of a type pattern, such as s in
    // `case String s`, to the type of the synthetic variable.
    // If there are multiple case constants then a new store is created for each case constant
    // and then they are lubbed. This method returns the lubbed result.
    AssignmentNode assign = n.getSwitchOperand();
    V switchValue = store.getValue(JavaExpression.fromNode(assign.getTarget()));
    // The value that this case matches, which refines the binding variable of a type pattern.
    V matchedValue = computeMatchedValue(n, store, getTestedReferenceValue(assign, switchValue));
    List<Node> selectorPartsToRefine = getSelectorPartsToRefine(n);
    for (Node caseOperand : n.getCaseOperands()) {
      S matchStore = thenStoreIn.copy();
      V caseValue = in.getValueOfSubNode(caseOperand);
      if (isCaseLabelBindingVariable(caseOperand)) {
        // Refine the binding variable of a type pattern by the value that this case matches, if it
        // is known, and by the facts that every successful match guarantees.
        JavaExpression bindingExpr = JavaExpression.fromNode(caseOperand);
        refineCaseLabelBindingVariable(matchStore, bindingExpr, matchedValue);
        // Use the refined value of the binding variable, not the value of `caseOperand`, which
        // was computed before the refinement, to refine the selector expression.  For example,
        // in the Nullness Checker, `case String s` implies that the selector is non-null.
        V refinedBindingValue = matchStore.getValue(bindingExpr);
        if (refinedBindingValue != null) {
          caseValue = refinedBindingValue;
        }
      }
      // The result does not report the refinement as a store change.  The analysis already
      // re-analyzes a successor whose store changes.  Reporting a change would make the analysis
      // re-analyze the successor even if its store did not change, and if the case is in a loop,
      // such as `for (;;) { switch (o) { case Object obj -> {} } }`, the analysis would not
      // terminate, because the store at the loop head never contains the refinement.
      TransferResult<V, S> result =
          new ConditionalTransferResult<>(
              finishValue(null, store), matchStore, elseStoreIn.copy(), false);
      // Refine each part of the selector expression that still denotes the value that the switch
      // tests.  For example, in `switch (field = saved)`, a guard might assign `field` but cannot
      // assign the local variable `saved`.
      for (Node selectorPartToRefine : selectorPartsToRefine) {
        result =
            strengthenAnnotationOfEqualTo(
                result, caseOperand, selectorPartToRefine, caseValue, switchValue, false);
      }
      // Update value of switch temporary variable
      result =
          strengthenAnnotationOfEqualTo(
              result, caseOperand, assign.getTarget(), caseValue, switchValue, false);

      // Lub the result of one case label constant with the result of the others.
      if (lubResult == null) {
        lubResult = result;
      } else {
        S thenStore = lubResult.getThenStore().leastUpperBound(result.getThenStore());
        S elseStore = lubResult.getElseStore().leastUpperBound(result.getElseStore());
        lubResult =
            new ConditionalTransferResult<>(
                null, thenStore, elseStore, lubResult.storeChanged() || result.storeChanged());
      }
    }
    assert lubResult != null
        : "@AssumeAssertion(nullness): a CaseNode has at least one case operand";
    Set<Node> guardSideEffectNodes = n.getGuardSideEffectNodes();
    if (n.guardMightHaveSideEffects() && guardSideEffectNodes != null) {
      // The guard runs only if one of this case's labels matches, and it might change the result
      // of a method call in the selector expression.  The store does not unrefine such a method
      // call at the guard's side effects, so clear its value immediately before each node of the
      // guard that might have a side effect.  A fact about the method call that holds before the
      // first such node can be used up to it, and a fact that the guard establishes after the last
      // one still reaches the body and the later cases.
      registerGuardSideEffectNodes(n, guardSideEffectNodes);
    } else if (n.guardMightHaveSideEffects()) {
      // The side effects of the guard occur at no known node, so clear the values from the store
      // that flows into the guard.  The store does not apply those side effects, so also clear
      // each part, and each binding variable of this case, that they might change.
      S guardStore = clearStaleSelectorValues(lubResult.getThenStore(), n, true, false);
      lubResult =
          new ConditionalTransferResult<>(
              lubResult.getResultValue(),
              guardStore,
              lubResult.getElseStore(),
              lubResult.storeChanged() || !guardStore.equals(lubResult.getThenStore()));
    }
    if (n.labelsUntested()) {
      // The CFG omits the test of this case's labels, so the facts that hold when one of this
      // case's labels matches hold after this node.
      return new RegularTransferResult<>(
          null, lubResult.getThenStore(), exceptionalStores, lubResult.storeChanged());
    }
    if (exceptionalStores != null) {
      return lubResult.withExceptionalStores(exceptionalStores);
    }
    return lubResult;
  }

  /**
   * Returns a copy of {@code store} with the effect of record accessor calls that might have side
   * effects applied. A case's record patterns invoke the accessors, but the CFG does not represent
   * the calls.
   *
   * @param store a store before the record accessor calls; is not side-effected by this method
   * @return a copy of {@code store} with the effect of the accessor calls applied
   */
  private S applyRecordAccessorSideEffects(S store) {
    S result = store.copy();
    result.updateForUnknownSideEffect();
    return result;
  }

  /**
   * Returns a copy of {@code store} without the values of (the parts of) the switch selector
   * expression of {@code n} that code with side effects might make stale. A value is cleared in two
   * situations:
   *
   * <ul>
   *   <li>A record accessor that a record pattern of {@code n}, or of a guard of {@code n}, invokes
   *       might change the selector expression. The CFG does not represent the accessor calls, so
   *       their effect on the selector expression is applied here. The caller passes true for
   *       {@code clearModifiable}, as it does for other code whose side effects might not occur at
   *       a node that unrefines the selector expression, such as a string conversion, a constructor
   *       that throws an exception, or a guard whose side effects occur at no known node. If the
   *       store applies the side effects, as it does for a record accessor, then a field access is
   *       not cleared: for it, {@code updateForUnknownSideEffect} keeps only facts that an
   *       assignment cannot falsify, such as a fact about an unassignable field or a monotonic
   *       qualifier like {@code @MonotonicNonNull}, so those facts remain valid. Otherwise, this
   *       method clears a field access but retains such facts about it; see {@link
   *       #getFieldValueAfterSideEffects}.
   *   <li>The store does not unrefine a method call whose receiver and arguments are unmodifiable
   *       at a side effect, such as one in a guard, even though the method might read mutable state
   *       that the side effect changes.
   * </ul>
   *
   * If the selector expression is an assignment, such as {@code switch (selector = saved)}, each
   * assignment target and the right-hand side are handled separately.
   *
   * <p>For a method call, this method clears the value of each subexpression that contains the
   * method call, not only of the whole selector expression. For example, for {@code switch
   * (holder().shape)}, it clears the values of both {@code holder().shape} and {@code holder()}.
   *
   * <p>If {@code clearModifiable} is true, this method also clears the value of each binding
   * variable of a type pattern that is a label of {@code n}, if code with side effects might change
   * it, because the binding variable is an alias of the value that the switch tests.
   *
   * @param store a store; not modified
   * @param n a case node
   * @param clearModifiable if true, also clear the value of each part that code with side effects
   *     might change, not only of each part that contains a method call
   * @param storeAppliesSideEffects true if {@link CFAbstractStore#updateForUnknownSideEffect}
   *     removes from the store the facts that the side effects might falsify, either before this
   *     call or when the analysis reaches the node where the side effects occur; ignored if {@code
   *     clearModifiable} is false
   * @return a copy of {@code store}, without the values of the parts of the selector expression
   *     that might be stale
   */
  private S clearStaleSelectorValues(
      S store, CaseNode n, boolean clearModifiable, boolean storeAppliesSideEffects) {
    S result = store.copy();
    // Clears the value of each visited subexpression that contains a method call.  Whether a
    // subexpression contains a method call is computed once, in postorder, from its children,
    // rather than by searching it again at each of its ancestors.
    JavaExpressionScanner<Void> methodCallClearer =
        new JavaExpressionScanner<>() {
          // True if a method call is in the expression that was most recently visited, or in one of
          // its earlier siblings that has been visited since their parent's visit began.
          private boolean containsMethodCall = false;

          @Override
          public Void visit(JavaExpression expr, Void p) {
            boolean earlierSiblingsContainMethodCall = containsMethodCall;
            containsMethodCall = false;
            super.visit(expr, p);
            // Now containsMethodCall is true if a child of `expr` contains a method call.
            if (expr instanceof MethodCall) {
              containsMethodCall = true;
            }
            if (containsMethodCall) {
              result.clearValue(expr);
            }
            containsMethodCall = earlierSiblingsContainMethodCall || containsMethodCall;
            return null;
          }
        };
    // A cast, as in `switch ((Outer) read())`, or a conditional expression, as in `switch (b ?
    // read() : other)`, is represented as Unknown, which would hide the method call in its operand.
    // So also clear the value of the operand of each cast and of each branch of each conditional
    // expression.  Clearing more values is sound, so this does not distinguish reference casts from
    // primitive ones.
    Deque<Node> parts = new ArrayDeque<>(splitAssignments(n.getSwitchOperand().getExpression()));
    while (!parts.isEmpty()) {
      Node part = parts.removeFirst();
      JavaExpression partExpr = JavaExpression.fromNode(part);
      V valueAfterSideEffects =
          clearModifiable ? getFieldValueAfterSideEffects(result, partExpr) : null;
      methodCallClearer.scan(partExpr, null);
      if (clearModifiable
          && !(storeAppliesSideEffects && partExpr instanceof FieldAccess)
          && mightBeChangedByOtherCode(partExpr)) {
        result.clearValue(partExpr);
      }
      if (valueAfterSideEffects != null && result.getValue(partExpr) == null) {
        // The code might assign the field, but it cannot falsify this fact.
        result.insertValue(partExpr, valueAfterSideEffects);
      }
      if (part instanceof TypeCastNode cast) {
        parts.addAll(splitAssignments(cast.getOperand()));
      } else if (part instanceof TernaryExpressionNode ternary) {
        parts.addAll(splitAssignments(ternary.getThenOperand()));
        parts.addAll(splitAssignments(ternary.getElseOperand()));
      }
    }
    if (clearModifiable) {
      // The binding variable of a type pattern of `n`, such as `first` in `case List<String> first
      // when r instanceof R(var items)`, is an alias of the tested value, and the accessor
      // `items()` might mutate that value.  Before the labels of `n` are tested, the binding
      // variable has no value, so clearing it does no harm.
      for (Node caseOperand : n.getCaseOperands()) {
        if (isCaseLabelBindingVariable(caseOperand)) {
          JavaExpression bindingExpr = JavaExpression.fromNode(caseOperand);
          if (mightBeChangedByOtherCode(bindingExpr)) {
            result.clearValue(bindingExpr);
          }
        }
      }
    }
    return result;
  }

  /**
   * Returns the part of the value of {@code expr} in {@code store} that code with arbitrary side
   * effects cannot falsify, if {@code expr} is a field access. For example, if {@code expr} is a
   * {@code @MonotonicNonNull} field that is non-null, then the field is still non-null after a side
   * effect that assigns it. This is the value that the store retains for the field at a call to a
   * method that is not side-effect-free.
   *
   * @param store a store; not modified
   * @param expr an expression
   * @return the value of {@code expr} after arbitrary side effects; null if {@code expr} is not a
   *     field access, if {@code store} has no value for it, if its receiver might evaluate to a
   *     different object after the side effects, or if the side effects might falsify the entire
   *     value
   */
  private @Nullable V getFieldValueAfterSideEffects(S store, JavaExpression expr) {
    if (analysis.atypeFactory.sideEffectsUnrefineAliases
        || !(expr instanceof FieldAccess fieldAccess)
        || fieldAccess.containsOfClass(MethodCall.class)
        || fieldAccess.getReceiver().isAssignableByOtherCode()) {
      return null;
    }
    V value = store.getValue(fieldAccess);
    return value == null
        ? null
        : store.newFieldValueAfterMethodCall(fieldAccess, analysis.atypeFactory, value);
  }

  /**
   * Records that each node in {@code sideEffectNodes}, which are the nodes of the guard of {@code
   * n} that might have a side effect, might change the result of a method call in the switch
   * selector expression of {@code n}. See {@link #clearStaleSelectorValuesBefore}.
   *
   * @param n a case node whose guard might have a side effect
   * @param sideEffectNodes the nodes of the guard of {@code n} that might have a side effect
   */
  private void registerGuardSideEffectNodes(CaseNode n, Set<Node> sideEffectNodes) {
    CompilationUnitTree root = analysis.checker.getPathToCompilationUnit().getCompilationUnit();
    @SuppressWarnings("interning:not.interned") // checking for identity, for caching
    boolean differentRoot = root != guardSideEffectNodesRoot;
    if (differentRoot) {
      // The nodes of another compilation unit's CFGs are not analyzed again.
      guardSideEffectNodeCases.clear();
      guardSideEffectNodesRoot = root;
    }
    for (Node sideEffectNode : sideEffectNodes) {
      guardSideEffectNodeCases
          .computeIfAbsent(sideEffectNode, k -> Collections.newSetFromMap(new IdentityHashMap<>()))
          .add(n);
    }
  }

  /**
   * Returns {@code input}, without the values of (the parts of) the switch selector expression that
   * {@code node} might make stale, if {@code node} is a node of a guard that might have a side
   * effect. The store does not unrefine a method call whose receiver and arguments are unmodifiable
   * at a side effect, even though the method might read mutable state that the side effect changes;
   * see {@link #clearStaleSelectorValues}. If {@code node} is a record pattern or a string
   * conversion, whose calls the CFG does not represent, or an object creation, whose side effects
   * the store applies only if the constructor returns normally, then this method also clears the
   * value of each part that those calls might change, such as a field. The analysis calls this
   * method before it calls the transfer function for {@code node}, so that the values are cleared
   * exactly where the side effect occurs: a fact that holds before {@code node} is available to the
   * earlier nodes of the guard, and a fact that {@code node} or a later node establishes, such as a
   * postcondition of a method that the guard calls, is kept.
   *
   * @param node a node that the analysis is about to analyze
   * @param input the input to the transfer function for {@code node}; not modified
   * @return {@code input}, or a new transfer input without the values of the selector expression
   *     that {@code node} might make stale
   */
  /*package-private*/ TransferInput<V, S> clearStaleSelectorValuesBefore(
      Node node, TransferInput<V, S> input) {
    if (guardSideEffectNodeCases.isEmpty()) {
      return input;
    }
    Set<CaseNode> cases = guardSideEffectNodeCases.get(node);
    if (cases == null) {
      return input;
    }
    // A record pattern in the guard, as in `r instanceof R(var c)`, invokes record accessors that
    // the CFG does not represent, so the store does not unrefine the selector expression at them.
    // Likewise, string conversion calls toString(), which the CFG does not represent.  The store
    // applies the side effects of a constructor, but only if the constructor returns normally; the
    // store for an exceptional successor is a copy of this method's result (see
    // CFAbstractAnalysis.callTransferFunction).  Such code might change a selector part that is not
    // a method call, such as a field.  Of these side effects, the store reflects on every path only
    // those of record accessors, which visitInstanceOf and visitCase apply.
    boolean storeAppliesSideEffects = node instanceof DeconstructorPatternNode;
    boolean clearModifiable =
        storeAppliesSideEffects
            || node instanceof StringConversionNode
            || node instanceof ObjectCreationNode;
    if (input.containsTwoStores()) {
      S thenStore = input.getThenStore();
      S elseStore = input.getElseStore();
      for (CaseNode n : cases) {
        thenStore =
            clearStaleSelectorValues(thenStore, n, clearModifiable, storeAppliesSideEffects);
        elseStore =
            clearStaleSelectorValues(elseStore, n, clearModifiable, storeAppliesSideEffects);
      }
      return new TransferInput<>(node, analysis, thenStore, elseStore);
    } else {
      S store = input.getRegularStore();
      for (CaseNode n : cases) {
        store = clearStaleSelectorValues(store, n, clearModifiable, storeAppliesSideEffects);
      }
      return new TransferInput<>(node, analysis, store);
    }
  }

  /**
   * Returns the nodes that {@link #visitCase} passes to {@link #strengthenAnnotationOfEqualTo} to
   * refine the parts of the switch selector expression (see {@link #splitAssignments}) that still
   * denote the value that the switch tests.
   *
   * <p>Each returned node is readable: none is the target of an assignment, because {@link
   * #strengthenAnnotationOfEqualTo} and its overrides may look up the value of the node, which
   * fails for an assignment target. For example, for {@code switch (x = (y = z))}, if every part
   * denotes the tested value, the result is the whole selector expression, whose value is the value
   * of all its parts and which {@link #strengthenAnnotationOfEqualTo} splits into {@code x}, {@code
   * y}, and {@code z}. If a guard might reassign {@code z} but not the local variables {@code x}
   * and {@code y}, then the whole selector expression and {@code y = z} would also refine {@code
   * z}, so the result contains, for each of {@code x} and {@code y}, a new node that reads it.
   *
   * <p>If the whole selector expression does not denote the tested value, the result also omits a
   * final right-hand side that names a variable that the selector expression assigns, such as
   * {@code x.next} in {@code switch (x = (this.saved = x.next))}.
   *
   * <p>{@link #visitCase} refines each returned node separately. A subclass whose annotations
   * relate expressions to one another can override {@link #visitCase} to relate the parts of all
   * the returned nodes, which hold the same value.
   *
   * @param n a case node
   * @return readable nodes whose parts are the parts of the switch selector expression to refine
   */
  protected List<Node> getSelectorPartsToRefine(CaseNode n) {
    Node selector = n.getSwitchOperand().getExpression();
    // True if the whole selector expression denotes the tested value.  The case labels are tested
    // against the value of the selector expression that was saved before the switch.  If the
    // selector expression might have changed since then, do not refine the whole of it.
    boolean refineSelectorExpression = selectorExpressionDenotesSwitchValue(n);
    // The assignments in the selector expression, outermost first, and the final right-hand side.
    List<AssignmentNode> assignments = new ArrayList<>();
    Node rhs = selector;
    while (rhs instanceof AssignmentNode assignment) {
      assignments.add(assignment);
      rhs = assignment.getExpression();
    }
    // The result might contain only a part of the selector expression, so check here whether an
    // assignment anywhere in the selector expression might change what `rhs` denotes, as in
    // `switch (x = (this.saved = x.next))`.
    boolean refineRhs =
        refineSelectorExpression
            || (selectorPartDenotesSwitchValue(n, rhs)
                && !mightDenoteOtherValueAfter(rhs, JavaExpression.fromNode(rhs), rhs, selector));
    // The assignments at index `firstWhole` and later denote the tested value, together with all
    // their parts.
    int firstWhole = assignments.size();
    while (refineRhs
        && firstWhole > 0
        && (refineSelectorExpression
            || selectorPartDenotesSwitchValue(n, assignments.get(firstWhole - 1).getTarget()))) {
      firstWhole--;
    }
    List<Node> result = new ArrayList<>(firstWhole + 1);
    for (int i = 0; i < firstWhole; i++) {
      Node target = assignments.get(i).getTarget();
      if (selectorPartDenotesSwitchValue(n, target)) {
        Node readable = readableCopyOfTarget(target);
        if (readable != null) {
          result.add(readable);
        }
      }
    }
    if (refineRhs) {
      result.add(firstWhole < assignments.size() ? assignments.get(firstWhole) : rhs);
    }
    return result;
  }

  /**
   * Returns a new node that reads the variable that {@code target} assigns, or null if this method
   * does not support the kind of {@code target}. The new node is not an lvalue, and the analysis
   * has no value for it.
   *
   * @param target the target of an assignment
   * @return a new node that reads the variable that {@code target} assigns, or null
   */
  private @Nullable Node readableCopyOfTarget(Node target) {
    Node result;
    if (target instanceof LocalVariableNode local) {
      result = new LocalVariableNode(local.getTree(), local.getReceiver());
    } else if (target instanceof FieldAccessNode field) {
      result = new FieldAccessNode(field.getTree(), field.getReceiver());
    } else {
      return null;
    }
    result.setInSource(target.getInSource());
    return result;
  }

  /**
   * Returns the value that the switch tests against a type pattern: usually {@code switchValue},
   * the value of the switch temporary variable. If the CFG unboxed the selector expression, as it
   * does for a selector of type {@code Integer} in a switch that has no {@code case null} label,
   * then the switch temporary variable holds the unboxed primitive. A type pattern, such as {@code
   * case Integer j}, matches the original reference, whose qualifiers can differ from those of the
   * primitive: for example, in the Interning Checker, every {@code int} is {@code @Interned} but an
   * {@code Integer} need not be. In that case, this method returns the value of the original
   * reference, which the analysis computed when the switch evaluated the selector expression.
   *
   * <p>The earlier cases that did not match narrow the switch temporary variable, and they narrow
   * the original reference in the same way. For example, after {@code case 1} does not match, the
   * Constant Value Checker refines the switch temporary variable from {@code @IntVal({1, 2})} to
   * {@code @IntVal(2)}. So, in each hierarchy in which the value of the switch temporary variable
   * is strictly below the value of the unboxed primitive, the result is the greatest lower bound of
   * the two values. In any other hierarchy, such as the Interning Checker's, the result is the
   * original reference's value: the result never takes the primitive's {@code @Interned}.
   *
   * @param assign the assignment of the switch selector expression to the switch temporary variable
   * @param switchValue the value of the switch temporary variable, or null
   * @return the value of the reference that the switch tests, or null if it is unknown
   */
  private @Nullable V getTestedReferenceValue(AssignmentNode assign, @Nullable V switchValue) {
    Node expr = assign.getExpression();
    if (expr instanceof MethodInvocationNode unboxed
        && expr.getType().getKind().isPrimitive()
        && !assign.getTarget().getType().getKind().isPrimitive()) {
      // The CFG represents unboxing as a call to a method such as `intValue()` on the reference.
      V referenceValue = analysis.getValue(unboxed.getTarget().getReceiver());
      V unboxedValue = analysis.getValue(expr);
      if (referenceValue == null || switchValue == null || unboxedValue == null) {
        return referenceValue;
      }
      return applyNarrowing(referenceValue, unboxedValue, switchValue);
    }
    return switchValue;
  }

  /**
   * Returns {@code value}, narrowed in each hierarchy in which {@code narrowedValue} is strictly
   * below {@code originalValue}: in such a hierarchy, the result is the greatest lower bound of
   * {@code value} and {@code narrowedValue}.
   *
   * @param value the value to narrow
   * @param originalValue a value before narrowing
   * @param narrowedValue {@code originalValue} after narrowing
   * @return {@code value}, narrowed in each hierarchy in which {@code narrowedValue} is strictly
   *     below {@code originalValue}
   */
  private V applyNarrowing(V value, V originalValue, V narrowedValue) {
    QualifierHierarchy qualHierarchy = analysis.atypeFactory.getQualifierHierarchy();
    TypeMirror type = value.getUnderlyingType();
    TypeMirror originalType = originalValue.getUnderlyingType();
    TypeMirror narrowedType = narrowedValue.getUnderlyingType();
    AnnotationMirrorSet annos = new AnnotationMirrorSet();
    boolean changed = false;
    for (AnnotationMirror anno : value.getAnnotations()) {
      AnnotationMirror original =
          qualHierarchy.findAnnotationInSameHierarchy(originalValue.getAnnotations(), anno);
      AnnotationMirror narrowed =
          qualHierarchy.findAnnotationInSameHierarchy(narrowedValue.getAnnotations(), anno);
      if (original != null
          && narrowed != null
          && !AnnotationUtils.areSame(original, narrowed)
          && qualHierarchy.isSubtypeShallow(narrowed, narrowedType, original, originalType)) {
        AnnotationMirror glb =
            qualHierarchy.greatestLowerBoundShallow(anno, type, narrowed, narrowedType);
        if (glb != null && !AnnotationUtils.areSame(glb, anno)) {
          annos.add(glb);
          changed = true;
          continue;
        }
      }
      annos.add(anno);
    }
    if (!changed) {
      return value;
    }
    V result = analysis.createAbstractValue(annos, type);
    return result == null ? value : result;
  }

  /**
   * Returns the value that case {@code n} matches, which refines the binding variable of a type
   * pattern that is a label of {@code n}: the value of the switch temporary variable, reconciled
   * with the current value of the selector expression if code that ran since the switch evaluated
   * the selector expression might have invalidated it. For a selector that the CFG unboxed, the
   * caller passes the value of the original reference instead of the value of the switch temporary
   * variable; see {@link #getTestedReferenceValue}.
   *
   * <p>If side effects can change the qualifiers of an object's aliases (see {@link
   * GenericAnnotatedTypeFactory#sideEffectsUnrefineAliases}), then a side effect, such as the guard
   * of an earlier case, might invalidate the refinement of the selector expression but not of the
   * switch temporary variable, which is an alias of it. For example, after {@code clear(xs)} in
   * {@code case List<?> l when clear(xs)}, where {@code clear} is annotated as
   * {@code @SideEffectsOnly("#1")}, the store keeps the refinement of the temporary variable but
   * not of {@code xs}. If the call is in a case label or a guard, then {@link
   * #unrefineSwitchSelectorAliases} also unrefines the temporary variable. In either case, if the
   * selector expression still evaluates to the object that the switch tests, this method returns
   * the current value of the selector expression, which the store updated for the side effect, so
   * that a stale refinement of the temporary variable does not refine the binding variable or
   * restore the refinement of the selector expression. Otherwise, see below.
   *
   * <p>The current value of the selector expression also reflects a postcondition of the side
   * effect, which the value of the temporary variable might not. For example, a call to a method
   * that is annotated {@code @EnsuresNonEmpty("#1")} refines the selector expression, whether the
   * call unrefines the temporary variable or, if the method is annotated
   * {@code @SideEffectsOnly("#1")} and the call is not in a case label or a guard (see {@link
   * #unrefineSwitchSelectorAliases}), keeps the temporary variable's earlier value.
   *
   * <p>If the selector expression is an assignment, such as {@code switch (field = saved)}, then
   * this method uses the current values of its parts that still evaluate to the object that the
   * switch tests, such as the local variable {@code saved}, even though a guard might have
   * reassigned {@code field}. If a side effect invalidated the refinement of one part but not of
   * the switch temporary variable, then the refinements of the other parts might be stale too, and
   * this method uses the least upper bound of the parts' values; otherwise, it uses the most
   * specific of their values, which reflects a guard's postcondition. A method call that changes
   * one part unrefines all the parts (see {@link #unrefineSwitchSelectorAliases}), so it does not
   * leave a stale refinement on another part, and the call's postconditions refine all the parts
   * that it cannot reassign (see {@link #shareFreshRefinementsAmongAliases}). Thus, a stale
   * refinement of one part does not restore a refinement that a side effect invalidated on another
   * part, and the least upper bound keeps the fresh refinements. This method ignores a part that
   * names a variable that the selector expression assigns, such as {@code x.next} in {@code switch
   * (x = (saved = x.next))}, because afterward the part denotes a different value than the one that
   * the switch tests.
   *
   * <p>If the selector expression is or contains a cast or a conditional expression, then this
   * method uses its operand or its branches, but only if the store has no value for the switch
   * temporary variable; see {@link #getCurrentSelectorValue}.
   *
   * <p>The result is null if code whose effects the store might not reflect might have had a side
   * effect, because the store's values for the switch temporary variable and the selector
   * expression might both be stale. For example, in {@code case List<?> l when ("" + o).isEmpty()},
   * the call to {@code o.toString()} might empty the list that the switch tests. This does not
   * apply to a record accessor that a record pattern invokes, because {@link #visitInstanceOf} and
   * {@link #visitCase} apply its effects to the store.
   *
   * <p>If the selector expression might no longer denote the value that the switch tests, such as a
   * field that a guard might have reassigned, then its current value cannot be used to reconcile.
   * The same holds if the selector expression has no current value to reconcile with, such as a
   * binary operation or a method call. In that case, unless a part of an assignment can be used,
   * this method returns {@code switchValue} if the store still holds a value for the switch
   * temporary variable, because a side effect that might change the qualifiers of the saved value
   * unrefines the temporary variable. For example, in {@code switch (fresh())}, a guard {@code
   * clearOnly(other)} cannot change the value that {@code fresh()} returned. Otherwise, if side
   * effects can unrefine aliases (see {@link
   * GenericAnnotatedTypeFactory#sideEffectsUnrefineAliases}), the refinement of the switch
   * temporary variable might be stale, and this method returns null.
   *
   * @param n a case node
   * @param store the store before {@code n}
   * @param switchValue the value of the switch temporary variable in {@code store}, or of the
   *     original reference if the CFG unboxed the selector expression; or null
   * @return the value that case {@code n} matches, or null if it is unknown
   */
  private @Nullable V computeMatchedValue(CaseNode n, S store, @Nullable V switchValue) {
    if (!n.sideEffectSinceSelector()) {
      return switchValue;
    }
    if (switchValue != null && !analysis.atypeFactory.sideEffectsUnrefineAliases) {
      return switchValue;
    }
    if (n.unrepresentedSideEffectSinceSelector()) {
      return null;
    }
    // The current value of the selector expression, or, if the selector expression is an
    // assignment such as `switch (field = saved)`, the most specific current value of its parts
    // that still evaluate to the object that the switch tests.  Each such part evaluates to the
    // same object, so each part's current value describes it.  In the example, a guard might
    // reassign `field`, but it cannot reassign the local variable `saved`.
    //
    // But if a side effect invalidated one part and not another, as `clearOnly(saved)` does for
    // `switch (saved = xs)` when `clearOnly` is annotated as `@SideEffectsOnly("#1")`, then the
    // refinement of the other part, `xs`, is stale, though it is a distinct expression.  If such a
    // side effect leaves the switch temporary variable in the store, then the invalidated part's
    // value is less specific than the temporary variable's.  (At the switch, every part is at least
    // as specific as the temporary variable.)  In that case, use the least upper bound of the
    // parts' values.  A side effect that removes the temporary variable from the store, such as a
    // call to an impure method, also removes the value of every part, so a part that is refined
    // afterward, such as by a postcondition, is not stale.  When side effects unrefine aliases, a
    // call that might change a part also unrefines the temporary variable (see
    // unrefineSwitchSelectorAliases), so the temporary variable's older value does not cause the
    // least upper bound to weaken the refinements that the call's postconditions give the parts.
    // A later method call that changes one part, as in a guard `ensureNonEmpty(xs) ||
    // clearOnly(saved)`, unrefines all the parts and the temporary variable (see
    // unrefineSwitchSelectorAliases), so it does not leave a stale refinement on another part, and
    // its postconditions refine all the parts that it cannot reassign (see
    // shareFreshRefinementsAmongAliases), so the parts' values are fresh.
    V selectorValue = null;
    V lubOfParts = null;
    boolean somePartInvalidated = false;
    Node switchTemporary = n.getSwitchOperand().getTarget();
    Node selector = n.getSwitchOperand().getExpression();
    for (Node selectorPart : splitAssignments(selector)) {
      JavaExpression partExpr = JavaExpression.fromNode(selectorPart);
      // The selector part might no longer evaluate to the object that the switch tests.  A method
      // call is excluded even if its receiver and arguments are unassignable, because the method
      // might read mutable state that the intervening code changed.  The store reflects a mutation
      // of that object, so the selector part's value need not be unmodifiable.
      if (partExpr.isAssignableByOtherCode() || partExpr.containsOfClass(MethodCall.class)) {
        continue;
      }
      // Skip a part that denotes a different value once the selector expression has been evaluated,
      // such as `x.next` in `switch (x = (saved = x.next))`.
      if (mightDenoteOtherValueAfter(selectorPart, partExpr, switchTemporary, selector)) {
        continue;
      }
      V partValue = getCurrentSelectorPartValue(store, selectorPart);
      if (partValue != null) {
        selectorValue =
            selectorValue == null ? partValue : moreSpecificValue(selectorValue, partValue);
        lubOfParts = lubOfParts == null ? partValue : lubOfParts.leastUpperBound(partValue);
        if (switchValue != null && !isAtLeastAsSpecific(partValue, switchValue)) {
          somePartInvalidated = true;
        }
      }
    }
    if (somePartInvalidated) {
      selectorValue = lubOfParts;
    }
    if (switchValue == null) {
      // A side effect unrefined the switch temporary variable and every stable expression that it
      // might have changed.  So the values of the operand of a cast and of the branches of a
      // conditional expression are not stale.  Only the final right-hand side of an assignment can
      // be such an expression, and it is the last part.  Do this even if another part has a value:
      // in `switch (saved = b ? xs : ys)`, the value of `saved` might be just its declared type,
      // which is less specific than the values of `xs` and `ys`.
      List<Node> selectorParts = splitAssignments(selector);
      selectorValue =
          moreSpecificValue(
              selectorValue,
              getCurrentSelectorValue(
                  store, selectorParts.get(selectorParts.size() - 1), selector));
    }
    if (selectorValue == null) {
      // There is no current value of the selector expression to reconcile with, as for a binary
      // operation, a method call, or a field that a guard might have reassigned.  A side effect
      // cannot change the qualifiers of a value unless side effects unrefine aliases.  Even if it
      // can, a value that the store still holds for the switch temporary variable is not stale:  a
      // call that might change the qualifiers of the saved value unrefines the temporary variable,
      // either in CFAbstractStore.updateForMethodCall or, if the call names a selector part or a
      // binding variable, in unrefineSwitchSelectorAliases.  Afterward, the temporary variable has
      // a value only if a postcondition of the call refines an alias of it (see
      // shareFreshRefinementsAmongAliases).  For example, in `switch (fresh())`, a guard
      // `clearOnly(other)` keeps the qualifiers of the value that `fresh()` returned, and a guard
      // `ensureOnly(first)` gives the temporary variable the qualifiers that the postcondition
      // gives `first`.
      if (!analysis.atypeFactory.sideEffectsUnrefineAliases
          || store.getValue(JavaExpression.fromNode(n.getSwitchOperand().getTarget())) != null) {
        return switchValue;
      }
      return null;
    }
    // Do not join with `switchValue`:  its refinement might be stale, and the join would discard a
    // postcondition that the intervening code established for the selector expression.
    return selectorValue;
  }

  /**
   * Returns the current value of the object that {@code expr} evaluated to when the switch
   * evaluated its selector expression, computed from the values in {@code store} of the expressions
   * that still denote that object. This method handles expressions that {@link JavaExpression}
   * cannot represent: the value of a reference cast is that of its operand, and the value of a
   * conditional expression is the least upper bound of the values of its branches. For example, for
   * {@code switch (b ? xs : ys)}, the result is {@code @NonEmpty} only if both {@code xs} and
   * {@code ys} are currently {@code @NonEmpty}.
   *
   * <p>The result is null for an assignment within a cast or a branch, as in {@code switch (b ?
   * (field = xs) : ys)}. A guard that changes the object through {@code field} does not unrefine
   * its alias {@code xs}, whose refinement is then stale.
   *
   * <p>The result is also null if an expression whose value is needed names a variable that the
   * selector expression assigns, such as {@code x.next} in {@code switch (x = (b ? x.next : ys))},
   * because afterward the expression denotes a different value than the one that the switch tests.
   *
   * @param store the store before a case node, in which the switch temporary variable has no value
   * @param expr the switch selector expression, or a part of it
   * @param selector the whole switch selector expression
   * @return the current value of the object that {@code expr} evaluated to, or null if it is
   *     unknown
   */
  private @Nullable V getCurrentSelectorValue(S store, Node expr, Node selector) {
    if (expr instanceof TypeCastNode cast
        && !cast.getType().getKind().isPrimitive()
        && !cast.getOperand().getType().getKind().isPrimitive()) {
      return getCurrentSelectorValue(store, cast.getOperand(), selector);
    }
    if (expr instanceof TernaryExpressionNode ternary) {
      V thenValue = getCurrentSelectorValue(store, ternary.getThenOperand(), selector);
      V elseValue = getCurrentSelectorValue(store, ternary.getElseOperand(), selector);
      return thenValue == null || elseValue == null ? null : thenValue.leastUpperBound(elseValue);
    }
    JavaExpression je = JavaExpression.fromNode(expr);
    if (je.isAssignableByOtherCode() || je.containsOfClass(MethodCall.class)) {
      // The expression might no longer denote the object that it evaluated to, or it is an
      // expression, such as an assignment, that this method does not handle.
      return null;
    }
    if (mightDenoteOtherValueAfter(expr, je, expr, selector)) {
      return null;
    }
    return getCurrentSelectorPartValue(store, expr);
  }

  /**
   * Returns true if {@code value1} is at least as specific as {@code value2} in every hierarchy:
   * that is, if the more specific of the two is {@code value1}. Returns false if they are
   * incomparable in some hierarchy.
   *
   * @param value1 an abstract value
   * @param value2 another abstract value
   * @return true if {@code value1} is at least as specific as {@code value2}
   */
  private boolean isAtLeastAsSpecific(V value1, V value2) {
    V mostSpecific = value1.mostSpecific(value2, value2);
    return mostSpecific != null
        && AnnotationUtils.areSame(mostSpecific.getAnnotations(), value1.getAnnotations());
  }

  /**
   * Returns the current value of {@code selectorPart}, which is the switch selector expression or,
   * if the selector expression is an assignment, one of its parts (see {@link #splitAssignments}).
   * The value is the more specific of the value in {@code store} and the unrefined value (see
   * {@link #getUnrefinedSelectorValue}).
   *
   * @param store the store before a case node
   * @param selectorPart the switch selector expression, or a part of it
   * @return the current value of {@code selectorPart}, or null if it is unknown, as for a binary
   *     operation
   */
  private @Nullable V getCurrentSelectorPartValue(S store, Node selectorPart) {
    JavaExpression partExpr = JavaExpression.fromNode(selectorPart);
    // A store cannot hold a value for some selector expressions, such as a literal or a binary
    // operation, and CFAbstractStore.getValue throws an exception for them.  Also, do not use the
    // store's value for a qualified `this`, such as `Outer.this`, which is a FieldAccessNode whose
    // expression is a ThisReference.  The store's value for every ThisReference is that of `this`,
    // which might be a different object.
    boolean isQualifiedThis =
        selectorPart instanceof FieldAccessNode && partExpr instanceof ThisReference;
    V partValue =
        !isQualifiedThis && CFAbstractStore.canInsertJavaExpression(partExpr)
            ? store.getValue(partExpr)
            : null;
    Tree partTree = selectorPart.getTree();
    if (partTree != null) {
      V declaredValue = getUnrefinedSelectorValue(partTree, selectorPart);
      if (declaredValue != null) {
        partValue = partValue == null ? declaredValue : moreSpecificValue(declaredValue, partValue);
      }
    }
    return partValue;
  }

  /**
   * Returns the abstract value of {@code selectorTree} without flow-sensitive refinement, or null
   * if {@code selectorTree}, without parentheses, is not an identifier, a member select, or a
   * literal.
   *
   * <p>For an identifier or a member select, this method does not use {@link #getValueFromFactory}.
   * The switch evaluates the selector expression before the guard of an earlier case runs. If the
   * analysis analyzes the enclosing method again, such as when the method contains a lambda
   * expression, then the factory returns the value that the previous analysis computed where the
   * switch evaluated the selector expression, which a side effect of the guard might have
   * invalidated. A side effect cannot change the value of a literal, so this method uses the
   * factory for a literal.
   *
   * @param selectorTree a switch selector expression
   * @param selectorNode the node for {@code selectorTree}
   * @return the abstract value of {@code selectorTree} without flow-sensitive refinement, or null
   */
  private @Nullable V getUnrefinedSelectorValue(Tree selectorTree, Node selectorNode) {
    if (selectorTree instanceof ExpressionTree exprTree) {
      selectorTree = TreeUtils.withoutParens(exprTree);
    }
    if (selectorTree instanceof LiteralTree) {
      return getValueFromFactory(selectorTree, selectorNode);
    }
    return switch (selectorTree.getKind()) {
      case IDENTIFIER, MEMBER_SELECT ->
          analysis.createAbstractValue(analysis.atypeFactory.getAnnotatedTypeLhs(selectorTree));
      default -> null;
    };
  }

  /**
   * Returns true if the switch selector expression (the right-hand side of {@code
   * n.getSwitchOperand()}) is known to still denote the value that the switch tests, at {@code n}.
   *
   * <p>The selector expression might not denote the tested value if code with side effects, such as
   * the guard of an earlier case or a record accessor that a record pattern invokes, ran after the
   * switch evaluated the selector expression (see {@link CaseNode#sideEffectSinceSelector()}). That
   * code cannot assign a local variable that it does not declare (JLS 14.11.1), but it can assign a
   * field, change the result of a method call, or mutate the object that the selector expression
   * evaluates to.
   *
   * @param n a case node
   * @return true if the switch selector expression still denotes the value that the switch tests
   */
  protected boolean selectorExpressionDenotesSwitchValue(CaseNode n) {
    return selectorPartDenotesSwitchValue(n, n.getSwitchOperand().getExpression());
  }

  /**
   * Returns true if {@code selectorPart} is known to still denote the value that the switch tests,
   * at {@code n}. {@code selectorPart} is the switch selector expression or, if the selector
   * expression is an assignment such as {@code switch (field = saved)}, one of its parts (see
   * {@link #splitAssignments}). Such a part might denote the tested value even if the whole
   * selector expression does not: in the example, a guard might assign {@code field} but cannot
   * assign the local variable {@code saved}.
   *
   * @param n a case node
   * @param selectorPart the selector expression of {@code n}, or a part of it
   * @return true if {@code selectorPart} still denotes the value that the switch tests
   */
  private boolean selectorPartDenotesSwitchValue(CaseNode n, Node selectorPart) {
    if (!n.sideEffectSinceSelector()) {
      return true;
    }
    JavaExpression selector = JavaExpression.fromNode(selectorPart);
    // A method call is excluded even if its receiver and arguments are unassignable, because the
    // method might read mutable state (such as a static field) that the intervening code changed.
    if (selector.containsOfClass(MethodCall.class)) {
      return false;
    }
    return !mightBeChangedByOtherCode(selector);
  }

  /**
   * Returns true if code with side effects, such as a guard or a record accessor, might change the
   * abstract value of {@code expr}. This mirrors the unrefinement that {@link CFAbstractStore}
   * performs at a side effect. Neither a guard nor a record accessor can assign a local variable
   * that is declared outside it.
   *
   * @param expr an expression
   * @return true if code with side effects might change the abstract value of {@code expr}
   */
  private boolean mightBeChangedByOtherCode(JavaExpression expr) {
    return analysis.atypeFactory.sideEffectsUnrefineAliases
        ? expr.isModifiableByOtherCode()
        : expr.isAssignableByOtherCode();
  }

  /**
   * Returns the abstract value of {@code (value1, value2)} that is more specific. If the two are
   * incomparable, then {@code value1} is returned. If either is null, the other is returned.
   *
   * @param value1 an abstract value, or null if no information is available
   * @param value2 another abstract value, or null if no information is available
   * @return the more specific value of the two parameters, or, if they are incomparable, {@code
   *     value1}; null if both parameters are null
   */
  @Pure
  public @PolyNull V moreSpecificValue(@PolyNull V value1, @PolyNull V value2) {
    if (value1 == null) {
      return value2;
    }
    if (value2 == null) {
      return value1;
    }
    return value1.mostSpecific(value2, value1);
  }

  @Override
  public TransferResult<V, S> visitVariableDeclaration(
      VariableDeclarationNode n, TransferInput<V, S> p) {
    S store = p.getRegularStore();
    return new RegularTransferResult<>(finishValue(null, store), store);
  }

  /**
   * Refines, in {@code store}, the binding variable {@code bindingExpr} of a type pattern in a case
   * label as {@link #refineBindingVariable} does, using {@code matchedValue}, the value that the
   * case matches.
   *
   * <p>{@code matchedValue} is the value of the switch temporary variable, reconciled with the
   * current value of the selector expression if code with side effects, such as the guard of an
   * earlier case, might have invalidated it. It is null if that value is unknown. An overriding
   * method should apply the facts that every successful match of a type pattern guarantees, such as
   * non-nullness, even if {@code matchedValue} is null.
   *
   * @param store the store to refine; side-effected by this method
   * @param bindingExpr the binding variable of a type pattern that is a case label
   * @param matchedValue the value that the case matches, or null if it is unknown
   */
  protected void refineCaseLabelBindingVariable(
      S store, JavaExpression bindingExpr, @Nullable V matchedValue) {
    if (matchedValue != null) {
      refineBindingVariable(store, bindingExpr, completeWithTypeVariableBound(matchedValue));
    }
  }

  /**
   * Refines the binding variable {@code bindingExpr} of a type pattern by {@code matchedAnnos}, the
   * qualifiers of the value that the pattern is matched against. For example, in
   *
   * <pre>{@code
   * if (o instanceof String s) ...
   * switch (o) { case String s -> ... }
   * }</pre>
   *
   * {@code bindingExpr} is {@code s} and {@code matchedAnnos} are the qualifiers of {@code o}. This
   * method refines {@code s} as if it were assigned a cast of {@code o}, as in {@code String s =
   * (String) o;}: {@code s} gets each qualifier of {@code o}, except that a qualifier that is not a
   * subtype of the qualifier upper bound of {@code String} is replaced by that bound. For example,
   * in the Interning Checker every {@code Class} is {@code @Interned}, so in {@code o instanceof
   * Class<?> c}, {@code c} is {@code @Interned} even if {@code o} is not.
   *
   * @param store the store to refine; side-effected by this method
   * @param bindingExpr the binding variable of a type pattern
   * @param matchedAnnos the qualifiers of the value that the type pattern is matched against,
   *     possibly already limited by the qualifiers of the binding variable's declared type
   */
  protected void refineBindingVariable(
      S store, JavaExpression bindingExpr, AnnotationMirrorSet matchedAnnos) {
    AnnotationMirrorSet limitedAnnos =
        analysis
            .atypeFactory
            .getQualifierUpperBounds()
            .limitToBound(bindingExpr.getType(), matchedAnnos);
    for (AnnotationMirror anno : limitedAnnos) {
      store.insertOrRefine(bindingExpr, anno);
    }
  }

  /**
   * Returns true if {@code caseOperand} is the binding variable of a type pattern that is a case
   * label, such as {@code s} in {@code case String s}.
   *
   * @param caseOperand a case operand of a {@link CaseNode}
   * @return true if {@code caseOperand} is the binding variable of a type pattern
   */
  private static boolean isCaseLabelBindingVariable(Node caseOperand) {
    return caseOperand instanceof LocalVariableNode localVariableNode
        && localVariableNode.getElement().getKind() == ElementKind.BINDING_VARIABLE;
  }

  @Override
  public TransferResult<V, S> visitWideningConversion(
      WideningConversionNode n, TransferInput<V, S> p) {
    TransferResult<V, S> result = super.visitWideningConversion(n, p);
    // Combine annotations from the operand with the wide type
    V operandValue = p.getValueOfSubNode(n.getOperand());
    V widenedValue = getWidenedValue(n.getType(), operandValue);
    result.setResultValue(widenedValue);
    return result;
  }

  /**
   * Returns an abstract value with the given {@code type} and the annotations from {@code
   * annotatedValue}, adapted for narrowing. This is only called at a narrowing conversion.
   *
   * @param type the type to narrow to
   * @param annotatedValue the type to narrow from
   * @return an abstract value with the given {@code type} and the annotations from {@code
   *     annotatedValue}; returns null if {@code annotatedValue} is null
   */
  @SideEffectFree
  protected @PolyNull V getNarrowedValue(TypeMirror type, @PolyNull V annotatedValue) {
    if (annotatedValue == null) {
      return null;
    }
    AnnotationMirrorSet narrowedAnnos =
        analysis.atypeFactory.getNarrowedAnnotations(
            annotatedValue.getAnnotations(),
            annotatedValue.getUnderlyingType().getKind(),
            type.getKind());

    return analysis.createAbstractValue(narrowedAnnos, type);
  }

  /**
   * Returns an abstract value with the given {@code type} and the annotations from {@code
   * annotatedValue}, adapted for widening. This is only called at a widening conversion.
   *
   * @param type the type to widen to
   * @param annotatedValue the type to widen from
   * @return an abstract value with the given {@code type} and the annotations from {@code
   *     annotatedValue}; returns null if {@code annotatedValue} is null
   */
  @SideEffectFree
  protected @PolyNull V getWidenedValue(TypeMirror type, @PolyNull V annotatedValue) {
    if (annotatedValue == null) {
      return null;
    }
    AnnotationMirrorSet widenedAnnos =
        analysis.atypeFactory.getWidenedAnnotations(
            annotatedValue.getAnnotations(),
            annotatedValue.getUnderlyingType().getKind(),
            type.getKind());

    return analysis.createAbstractValue(widenedAnnos, type);
  }

  /**
   * Returns an abstract value with the given primitive {@code type} and the annotations from {@code
   * annotatedValue}, adapted for unboxing by {@link AnnotatedTypeFactory#getUnboxedAnnotations} and
   * limited to the qualifier upper bound of {@code type} (see {@link
   * QualifierUpperBounds#limitToBound}). For example, the Lock Checker unboxes a
   * {@code @GuardedBy("lock")} value to a {@code @GuardedBy({}) int}, because an {@code int} is a
   * copy that no lock guards. This is only called at an unboxing conversion.
   *
   * <p>If {@code annotatedValue} lacks an annotation in some hierarchy and its type is a type
   * variable, such as {@code T} for {@code T extends @Odd Integer}, or a wildcard bounded by one,
   * such as {@code ? extends T}, then this method uses the effective annotation of the type
   * variable's upper bound in that hierarchy.
   *
   * <p>In each hierarchy in which the adapted annotations still lack an annotation, as they do if
   * {@link AnnotatedTypeFactory#getUnboxedAnnotations} omits that hierarchy, the result has the
   * annotation of {@code fallback}, limited to the qualifier upper bound of {@code type}.
   *
   * @param type the primitive type to unbox to
   * @param annotatedValue a value to unbox
   * @param fallback a value whose annotations complete the result, or null
   * @return an abstract value with the given {@code type} and the annotations from {@code
   *     annotatedValue}, adapted for unboxing; returns null if {@code annotatedValue} is null or if
   *     the result lacks an annotation in some hierarchy
   */
  @SideEffectFree
  protected @Nullable V getUnboxedValue(
      TypeMirror type, @Nullable V annotatedValue, @Nullable V fallback) {
    if (annotatedValue == null) {
      return null;
    }
    AnnotationMirrorSet unboxedAnnos =
        analysis.atypeFactory.getUnboxedAnnotations(
            completeWithTypeVariableBound(annotatedValue), type.getKind());
    // The return type is @Nullable, not @PolyNull as for getWidenedValue(), because the result can
    // be null even when `annotatedValue` is non-null:  createAbstractValue() returns null if the
    // completed annotations lack an annotation in some hierarchy.
    return createAbstractValue(unboxedAnnos, type, fallback);
  }

  /**
   * Returns the annotations of {@code value}. If the type of {@code value} is a type variable, the
   * result also contains, in each hierarchy in which {@code value} lacks an annotation, the
   * annotation of the nearest of the type variable's (transitive) upper bounds that has one in that
   * hierarchy. A value whose type is a type variable lacks an annotation in a hierarchy when its
   * qualifier in that hierarchy is that of the type variable. For example, the result for a value
   * of type {@code T} without annotations is {@code @IntVal(1)} for {@code T extends @IntVal(1)
   * Integer}. For {@code U extends @IntVal(1) T} and {@code T extends @IntVal({1, 2}) Integer}, the
   * result for a value of type {@code U} without annotations is also {@code @IntVal(1)}.
   *
   * <p>If the type of {@code value} is a wildcard or a captured type variable, such as {@code ?
   * extends T} or its capture, this method uses the type variable that bounds it, such as {@code
   * T}.
   *
   * @param value an abstract value
   * @return the annotations of {@code value}, completed with the annotations of the upper bound of
   *     its type if that type is a type variable
   */
  private AnnotationMirrorSet completeWithTypeVariableBound(V value) {
    AnnotationMirrorSet annos = value.getAnnotations();
    QualifierHierarchy qualHierarchy = analysis.atypeFactory.getQualifierHierarchy();
    if (annos.size() == qualHierarchy.getTopAnnotations().size()) {
      return annos;
    }
    // Find the declared type variable that bounds the type of `value`.  A wildcard or a captured
    // type variable has no declaration whose annotations give its bound, so use its upper bound.
    TypeMirror type = value.getUnderlyingType();
    while (true) {
      if (type instanceof WildcardType wildcard && wildcard.getExtendsBound() != null) {
        type = wildcard.getExtendsBound();
      } else if (TypesUtils.isCapturedTypeVariable(type)) {
        type = ((TypeVariable) type).getUpperBound();
      } else {
        break;
      }
    }
    if (type.getKind() != TypeKind.TYPEVAR || TypesUtils.isCapturedOrSyntheticTypeVariable(type)) {
      return annos;
    }
    AnnotatedTypeVariable typeVar =
        (AnnotatedTypeVariable)
            analysis.atypeFactory.getAnnotatedType(((TypeVariable) type).asElement());
    AnnotationMirrorSet result = new AnnotationMirrorSet(annos);
    // Search the bounds outward from the type variable, and take each missing annotation from the
    // nearest bound that has one in its hierarchy.  For example, for `U extends @IntVal(1) T` and
    // `T extends @IntVal({1, 2}) Integer`, the result for `U` is `@IntVal(1)`.
    // AnnotatedTypes.findEffectiveAnnotations would skip the annotation on the bound `T`.
    int numHierarchies = qualHierarchy.getTopAnnotations().size();
    AnnotatedTypeMirror bound = typeVar.getUpperBound();
    while (result.size() < numHierarchies) {
      switch (bound.getKind()) {
        case TYPEVAR -> {
          addMissingAnnotations(result, bound.getPrimaryAnnotations(), qualHierarchy);
          bound = ((AnnotatedTypeVariable) bound).getUpperBound();
        }
        case WILDCARD -> {
          addMissingAnnotations(result, bound.getPrimaryAnnotations(), qualHierarchy);
          bound = ((AnnotatedWildcardType) bound).getExtendsBound();
        }
        default -> {
          // A declared type or an intersection type ends the search.
          addMissingAnnotations(
              result, AnnotatedTypes.findEffectiveAnnotations(qualHierarchy, bound), qualHierarchy);
          return result;
        }
      }
    }
    return result;
  }

  /**
   * Adds to {@code result} each annotation in {@code annos} for whose hierarchy {@code result} has
   * no annotation.
   *
   * @param result the set to add to
   * @param annos the annotations to add if their hierarchies are missing from {@code result}
   * @param qualHierarchy the qualifier hierarchy
   */
  private static void addMissingAnnotations(
      AnnotationMirrorSet result, AnnotationMirrorSet annos, QualifierHierarchy qualHierarchy) {
    for (AnnotationMirror anno : annos) {
      if (qualHierarchy.findAnnotationInSameHierarchy(result, anno) == null) {
        result.add(anno);
      }
    }
  }

  /**
   * Returns an abstract value with the given boxed {@code type} and the annotations from {@code
   * annotatedValue}, adapted for boxing by {@link AnnotatedTypeFactory#getBoxedAnnotations} and
   * limited to the qualifier upper bound of {@code type} (see {@link
   * QualifierUpperBounds#limitToBound}). This is only called at a boxing conversion.
   *
   * <p>In each hierarchy in which the adapted annotations lack an annotation, as they do if {@link
   * AnnotatedTypeFactory#getBoxedAnnotations} omits that hierarchy, the result has the annotation
   * of {@code fallback}, limited to the qualifier upper bound of {@code type}.
   *
   * @param type the boxed primitive type to box to, such as {@code Integer}
   * @param annotatedValue a value to box
   * @param fallback a value whose annotations complete the result, or null
   * @return an abstract value with the given {@code type} and the annotations from {@code
   *     annotatedValue}, adapted for boxing; returns null if {@code annotatedValue} is null or if
   *     the result lacks an annotation in some hierarchy
   */
  @SideEffectFree
  protected @Nullable V getBoxedValue(
      TypeMirror type, @Nullable V annotatedValue, @Nullable V fallback) {
    if (annotatedValue == null) {
      return null;
    }
    AnnotationMirrorSet boxedAnnos =
        analysis.atypeFactory.getBoxedAnnotations(
            annotatedValue.getAnnotations(), analysis.getTypes().unboxedType(type).getKind());
    // The return type is @Nullable, not @PolyNull; see the comment in getUnboxedValue().
    return createAbstractValue(boxedAnnos, type, fallback);
  }

  /**
   * Returns an abstract value with the given {@code type} and {@code annos}, plus the annotation of
   * {@code fallback} in each hierarchy in which {@code annos} lacks an annotation, limited to the
   * qualifier upper bound of {@code type} (see {@link QualifierUpperBounds#limitToBound}).
   *
   * <p>The limit applies to the completed annotations, because {@code fallback} need not respect
   * the bound of {@code type}. For example, for the unboxing of an enhanced for loop's element, as
   * in {@code for (int x : anIntegerArray)}, {@code fallback} might be the boxed element.
   *
   * @param annos the annotations of the result; might lack an annotation in some hierarchy
   * @param type the type of the result
   * @param fallback a value whose annotations complete {@code annos}, or null
   * @return an abstract value with the given {@code type} and {@code annos}, completed from {@code
   *     fallback} and limited to the qualifier upper bound of {@code type}; null if the result
   *     lacks an annotation in some hierarchy
   */
  @SideEffectFree
  private @Nullable V createAbstractValue(
      AnnotationMirrorSet annos, TypeMirror type, @Nullable V fallback) {
    if (fallback != null) {
      QualifierHierarchy qualHierarchy = analysis.atypeFactory.getQualifierHierarchy();
      AnnotationMirrorSet completed = null;
      for (AnnotationMirror fallbackAnno : fallback.getAnnotations()) {
        if (qualHierarchy.findAnnotationInSameHierarchy(annos, fallbackAnno) == null) {
          if (completed == null) {
            completed = new AnnotationMirrorSet(annos);
          }
          completed.add(fallbackAnno);
        }
      }
      if (completed != null) {
        annos = completed;
      }
    }
    annos = analysis.atypeFactory.getQualifierUpperBounds().limitToBound(type, annos);
    return analysis.createAbstractValue(annos, type);
  }

  @Override
  public TransferResult<V, S> visitNarrowingConversion(
      NarrowingConversionNode n, TransferInput<V, S> p) {
    TransferResult<V, S> result = super.visitNarrowingConversion(n, p);
    // Combine annotations from the operand with the narrow type
    V operandValue = p.getValueOfSubNode(n.getOperand());
    V narrowedValue = getNarrowedValue(n.getType(), operandValue);
    result.setResultValue(narrowedValue);
    return result;
  }

  @Override
  public TransferResult<V, S> visitStringConversion(StringConversionNode n, TransferInput<V, S> p) {
    TransferResult<V, S> result = super.visitStringConversion(n, p);
    result.setResultValue(p.getValueOfSubNode(n.getOperand()));
    return result;
  }

  @Override
  public TransferResult<V, S> visitExpressionStatement(
      ExpressionStatementNode n, TransferInput<V, S> vsTransferInput) {
    // Merge the input
    S info = vsTransferInput.getRegularStore();
    return new RegularTransferResult<>(finishValue(null, info), info);
  }

  /**
   * Inserts newAnno as the value into all stores (conditional or not) in the result for target.
   * This is a utility method for subclasses.
   *
   * @param result the TransferResult holding the stores to modify
   * @param target the receiver whose value should be modified
   * @param newAnno the new value
   */
  protected void insertIntoStores(
      TransferResult<V, S> result, JavaExpression target, AnnotationMirror newAnno) {
    if (result.containsTwoStores()) {
      result.getThenStore().insertValue(target, newAnno);
      result.getElseStore().insertValue(target, newAnno);
    } else {
      result.getRegularStore().insertValue(target, newAnno);
    }
  }

  /**
   * Inserts {@code newAnno} into all stores (conditional or not) in the result for {@code target},
   * while permitting non-deterministic values to be stored. This is a utility method for
   * subclasses.
   *
   * @param result the {@link TransferResult} holding the stores to modify
   * @param target the {@link JavaExpression} for which the stores should be modified to contain the
   *     value {@code newAnno}
   * @param newAnno the new value
   */
  protected static void insertIntoStoresPermitNonDeterministic(
      TransferResult<CFValue, CFStore> result, JavaExpression target, AnnotationMirror newAnno) {
    if (result.containsTwoStores()) {
      result.getThenStore().insertValuePermitNondeterministic(target, newAnno);
      result.getElseStore().insertValuePermitNondeterministic(target, newAnno);
    } else {
      result.getRegularStore().insertValuePermitNondeterministic(target, newAnno);
    }
  }
}
