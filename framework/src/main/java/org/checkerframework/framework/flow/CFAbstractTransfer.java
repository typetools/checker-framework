package org.checkerframework.framework.flow;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.tools.javac.code.Symbol.ClassSymbol;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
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
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.block.ExceptionBlock;
import org.checkerframework.dataflow.cfg.block.SingleSuccessorBlock;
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
import org.checkerframework.dataflow.cfg.node.MethodAccessNode;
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
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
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
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TreeUtilsAfterJava17.PatternCaseLabelUtils;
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
   * True if {@link #processPostconditionsAndConditionalPostconditions} should not report a contract
   * that does not parse, because an earlier pass over the same contracts for the same invocation
   * reported it. {@link #visitUnboxingCall} and {@link #visitBoxingCall} process the contracts once
   * per store.
   */
  private boolean suppressContractParseErrors = false;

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

  /**
   * A method access merges the then-store and else-store of its input, as most nodes do; see {@link
   * #createTransferResult}.
   *
   * <p>The exception is the target of an unboxing or boxing call, such as {@code
   * isNonNull(x).booleanValue} or {@code Boolean.valueOf}. The then-store and else-store of its
   * input describe the value being unboxed or boxed, so the method access passes them along for the
   * call to use; see {@link #visitUnboxingCall} and {@link #visitBoxingCall}.
   */
  @Override
  public TransferResult<V, S> visitMethodAccess(MethodAccessNode n, TransferInput<V, S> in) {
    if (in.containsTwoStores() && (isTargetOfUnboxingCall(n) || isTargetOfBoxingCall(n))) {
      return createTransferResultKeepingStores(getValueFromFactory(n), in);
    }
    return super.visitMethodAccess(n, in);
  }

  /**
   * Returns true if the given method access is the target of an unboxing call.
   *
   * @param n a method access
   * @return true if the method access is the target of an unboxing call
   */
  @SuppressWarnings("interning:not.interned") // CFG node identity
  private static boolean isTargetOfUnboxingCall(MethodAccessNode n) {
    // Cheap filter: an unboxing method is declared in a boxed primitive type.  This avoids
    // scanning the block for most method accesses.  Test the declaring type rather than the
    // receiver's type, which may be a type variable with a boxed-primitive bound, as in
    // `((T) b).booleanValue()` where `T extends Boolean`.  An unboxing method also has no
    // parameters and returns a primitive.
    ExecutableElement method = n.getMethod();
    if (!method.getParameters().isEmpty() || !method.getReturnType().getKind().isPrimitive()) {
      return false;
    }
    TypeElement declaringType = ElementUtils.enclosingTypeElement(method);
    if (declaringType == null || !TypesUtils.isBoxedPrimitive(declaringType.asType())) {
      return false;
    }
    return nextNode(n) instanceof MethodInvocationNode call
        && call.isUnboxing()
        && call.getTarget() == n;
  }

  /**
   * Returns true if the given method access is the target of a boxing call that the CFG builder
   * inserted, such as {@code Boolean.valueOf} in {@code Boolean.valueOf(isNonNull(x))}.
   *
   * @param n a method access
   * @return true if the method access is the target of a boxing call
   */
  @SuppressWarnings("interning:not.interned") // CFG node identity
  private static boolean isTargetOfBoxingCall(MethodAccessNode n) {
    // Cheap filter: the receiver of a boxing call is the name of a boxed primitive type.  This
    // avoids scanning the block for most method accesses.
    if (!(n.getReceiver() instanceof ClassNameNode)
        || !TypesUtils.isBoxedPrimitive(n.getReceiver().getType())) {
      return false;
    }
    return nextNode(n) instanceof MethodInvocationNode call
        && call.isBoxing()
        && call.getTarget() == n;
  }

  /**
   * Returns true if the given class name is the receiver of the target of a boxing call that the
   * CFG builder inserted, such as {@code Boolean} in {@code Boolean.valueOf(isNonNull(x))}.
   *
   * @param n a class name
   * @return true if the class name is the receiver of the target of a boxing call
   */
  @SuppressWarnings("interning:not.interned") // CFG node identity
  private static boolean isClassOfBoxingCall(ClassNameNode n) {
    // Cheap filter: the class of a boxing call is a boxed primitive type.  This avoids scanning the
    // block for most class names.
    if (!TypesUtils.isBoxedPrimitive(n.getType())) {
      return false;
    }
    return nextNode(n) instanceof MethodAccessNode access
        && access.getReceiver() == n
        && isTargetOfBoxingCall(access);
  }

  /**
   * Returns the node that the given node passes its transfer result to: the next node in its block
   * or, if the given node is the last node of its block, the first node of the block's successor.
   * Returns null if there is no such node or if the block has more than one successor.
   *
   * @param n a node
   * @return the node after {@code n}, or null if there is no single such node
   */
  @SuppressWarnings("interning:not.interned") // CFG node identity
  private static @Nullable Node nextNode(Node n) {
    Block block = n.getBlock();
    if (block == null) {
      return null;
    }
    // The next node follows n in its block or, if n can throw an exception, begins the block that
    // succeeds it.
    List<Node> nodes = block.getNodes();
    int i = 0;
    while (i < nodes.size() && nodes.get(i) != n) {
      i++;
    }
    i++;
    if (i >= nodes.size()) {
      if (!(block instanceof SingleSuccessorBlock ssb)) {
        return null;
      }
      block = ssb.getSuccessor();
      if (block == null || block.getNodes().isEmpty()) {
        return null;
      }
      nodes = block.getNodes();
      i = 0;
    }
    return nodes.get(i);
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

    if (in.containsTwoStores() && isClassOfBoxingCall(n)) {
      // The then-store and else-store describe the value being boxed.  Pass them along for the
      // boxing call to use; see visitBoxingCall.
      return createTransferResultKeepingStores(value, in);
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
   * @param firstValue the abstract value that might be more precise
   * @param secondValue the abstract value that might be less precise
   * @param res the previous result
   * @param notEqualTo if true, indicates that the logic is flipped (i.e., the information is added
   *     to the {@code elseStore} instead of the {@code thenStore}) for a not-equal comparison
   * @return the conditional transfer result (if information has been added), or {@code res}
   */
  protected TransferResult<V, S> strengthenAnnotationOfEqualTo(
      TransferResult<V, S> res,
      Node firstNode,
      Node secondNode,
      V firstValue,
      V secondValue,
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
   * k} in {@code (rows[k] = f(k = 1)) == saved}, or if the other operand might reassign it.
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
    if (!dependentTypesHelper.hasDependentAnnotations()) {
      // No transfer function tracks which variables an expression names.
      return false;
    }
    if (!part.isLValue()) {
      return dependentTypesHelper.mightNameVariableAssignedIn(
          partExpr.toString(), firstNode, secondNode);
    }
    // `part` is the target of an assignment within one operand.  Examine the variables that
    // determine which variable or element it denotes:  the assignment to the target itself does not
    // change that.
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
    // result's value was already passed to finishValue() when the result was visited (or, for a
    // result that is converted to the lambda's return type, when the conversion was visited), so
    // do not pass it to finishValue() again.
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
    S store = p.getRegularStore();
    // add new information based on postcondition
    processPostconditions(n, store, constructorElt, newClassTree);
    // TODO: This does not call `store.updateForMethodCall`, so a constructor's
    // `@SideEffectsOnly` annotation has no effect yet on type refinement at a `new` expression.
    return super.visitObjectCreation(n, p);
  }

  @Override
  public TransferResult<V, S> visitMethodInvocation(
      MethodInvocationNode n, TransferInput<V, S> in) {

    if (n.isUnboxing()) {
      return visitUnboxingCall(n, in);
    }
    if (n.isBoxing() && in.containsTwoStores()) {
      return visitBoxingCall(n, in);
    }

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
    // For a boxing conversion, do not store the adapted value `resValue`:  a later conversion of
    // the same value would read it from the store and adapt it again, and a later explicit call
    // such as `Integer.valueOf(x)` would get the adapted value.  Instead, store the unadapted
    // value, so that a postcondition about the call, such as one about `Integer.valueOf(#1)`, can
    // read it.  For the boxing of an enhanced for loop's element, `factoryValue` is the element
    // before the conversion, which is not the call's value, so keep just the store's value.
    // (visitUnboxingCall and visitBoxingCall do the same.)
    V unadaptedValue =
        (n.isBoxing() && n.getIterableExpression() != null)
            ? storeValue
            : moreSpecificValue(factoryValue, storeValue);
    V resValue =
        n.isBoxing()
            ? getBoxingCallValue(n, in, factoryValue, storeValue)
            : moreSpecificValue(factoryValue, storeValue);

    // Create the exceptional stores before `store` is updated with facts that hold only if the
    // method returns normally, such as its postconditions and the value of the method call.
    S exceptionalStore = store.copy();
    if (!analysis.atypeFactory.isSideEffectFree(method)) {
      // The method might have side effects before it throws an exception.  The method call has no
      // value on the exceptional paths.
      exceptionalStore.updateForMethodCall(n, null);
    }
    Map<TypeMirror, S> exceptionalStores = makeExceptionalStores(n, exceptionalStore);

    store.updateForMethodCall(n, unadaptedValue);

    // add new information based on postcondition
    processPostconditions(n, store, method, invocationTree);

    S thenStore = store;
    S elseStore = thenStore.copy();

    // add new information based on conditional postcondition
    processConditionalPostconditions(n, method, invocationTree, thenStore, elseStore);

    return new ConditionalTransferResult<>(
        finishValue(resValue, thenStore, elseStore), thenStore, elseStore, exceptionalStores);
  }

  /**
   * Returns a store for each exceptional path out of the block that contains {@code node}.
   *
   * @param node a method invocation
   * @param store the store that holds if {@code node} throws an exception
   * @return a map from each exception type that {@code node} might throw to a copy of {@code
   *     store}. The keys are those of {@link ExceptionBlock#getExceptionalSuccessors()}.
   */
  private Map<TypeMirror, S> makeExceptionalStores(MethodInvocationNode node, S store) {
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
   * The transfer function for an unboxing call, such as {@code booleanValue()}, that the CFG
   * inserts. Such a call has no side effects, and its result equals its receiver. Therefore, the
   * call keeps its receiver's stores, including any separate then-store and else-store. For a
   * {@code Boolean} receiver, those hold the facts that are true when the receiver is true or
   * false, respectively.
   *
   * <p>There is no whole-program inference, because the unboxing method is a JDK method of a boxed
   * primitive type.
   *
   * @param n an unboxing call
   * @param in the transfer input
   * @return the transfer result for {@code n}
   */
  private TransferResult<V, S> visitUnboxingCall(MethodInvocationNode n, TransferInput<V, S> in) {
    ExecutableElement method = n.getTarget().getMethod();
    // The CFG builds a tree for each unboxing call, but a custom CFG might not.  The computation of
    // `factoryValue` handles a missing tree.  (JavaExpression.fromNode, which the store lookups and
    // updates below use, does not require a tree.)
    ExpressionTree unboxingTree = n.getTree();
    ExpressionTree iterableExpression = n.getIterableExpression();

    S thenStore = in.getThenStore();
    S elseStore = in.getElseStore();

    // Determine the abstract value for the method call.
    V factoryValue;
    if (unboxingTree != null) {
      factoryValue = getValueFromFactory(unboxingTree, n);
    } else if (iterableExpression == null) {
      // Without a tree, use the declared return type of the unboxing method, which is what the
      // type factory gives a call with a tree.  Then the call has a value even if neither store
      // has one, and the declared return type completes the adapted receiver value below.
      factoryValue =
          analysis.createAbstractValue(
              analysis.atypeFactory.getAnnotatedType(method).getReturnType());
    } else {
      // For the unboxing of an enhanced for loop's element, use the element before unboxing, as
      // `getValueFromFactory` does for a call with a tree.
      factoryValue =
          analysis.createAbstractValue(
              analysis.atypeFactory.getIterableElementType(iterableExpression));
    }
    // look up the call's value in the stores (if possible)
    V thenStoreValue = thenStore.getValue(n);
    V elseStoreValue = elseStore.getValue(n);
    V storeValue =
        (thenStoreValue == null || elseStoreValue == null)
            ? null
            : thenStoreValue.leastUpperBound(elseStoreValue);
    V resValue = moreSpecificValue(factoryValue, storeValue);
    // For an unboxing conversion such as the `x.intValue()` that the CFG builder inserts for `x`,
    // `factoryValue` (the type that the type factory computes for the call) comes from the
    // declared return type of `intValue()`, which lacks the qualifiers of `x`.  So also use the
    // qualifiers of `x`, the value being unboxed.  Where the two are incomparable, the qualifier
    // of `x` wins, because the declared return type, such as `@FenumUnqualified int`, says
    // nothing about `x`.
    V receiverValue = in.getValueOfSubNode(n.getTarget().getReceiver());
    // Adapt `factoryValue` too, so that its qualifiers cannot override the qualifiers that
    // `getUnboxedAnnotations` gives the unboxed value.  For the unboxing of an enhanced for
    // loop's element, as in `for (int x : anIntegerArray)`, `factoryValue` is the type of the
    // element before unboxing, such as `@Interned Integer`.  Otherwise, `factoryValue` is the
    // declared return type of the unboxing method, such as `@NotPromoted int`.  Adapt
    // `storeValue` as well:  the unboxing conversion has the same key in the store as an
    // explicit call such as `x.intValue()`, whose stored value has not been adapted for
    // unboxing.  (A conversion does not store its adapted value; see below.)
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
    // receiver value.  Otherwise, as for an enhanced for loop's element, `fallback` does.
    resValue =
        moreSpecificValue(
            getUnboxedValue(n.getType(), receiverValue, resValue != null ? resValue : fallback),
            resValue);

    // Create the exceptional stores before `thenStore` and `elseStore` are updated with facts that
    // hold only if the call returns normally, such as its postconditions and its value.  The call
    // has no side effects, so the input store holds on the exceptional paths.
    Map<TypeMirror, S> exceptionalStores = makeExceptionalStores(n, in.getRegularStore());

    // Do not store the adapted value `resValue`:  a later conversion of the same value would read
    // it from the store and adapt it again, and a later explicit call such as `x.intValue()` would
    // get the adapted value.  Instead, store in each store the unadapted value for that store, so
    // that a postcondition about the call, such as one about `#1.intValue()`, can read it.  For the
    // unboxing of an enhanced for loop's element, `factoryValue` is the element before unboxing,
    // which is not the call's value, so keep just the store's value.
    boolean factoryValueIsCallValue = n.getIterableExpression() == null;
    JavaExpression callExpr = JavaExpression.fromNode(n);
    thenStore.replaceValue(
        callExpr,
        factoryValueIsCallValue ? moreSpecificValue(factoryValue, thenStoreValue) : thenStoreValue);
    elseStore.replaceValue(
        callExpr,
        factoryValueIsCallValue ? moreSpecificValue(factoryValue, elseStoreValue) : elseStoreValue);

    // add new information based on postcondition and conditional postcondition
    // Each contract is processed once per store.  Report a contract that does not parse only on
    // the first pass over it, so that the error is reported once, as for another method call.
    processPostconditions(n, thenStore, method, unboxingTree);
    suppressContractParseErrors = true;
    try {
      processPostconditions(n, elseStore, method, unboxingTree);
    } finally {
      suppressContractParseErrors = false;
    }
    Boolean receiverConstant = NodeUtils.constantBooleanValue(n.getTarget().getReceiver());
    if (receiverConstant == null) {
      processConditionalPostconditions(n, method, unboxingTree, thenStore, elseStore);
    } else {
      // The call always returns `receiverConstant`, so only the conditional postconditions for
      // that result hold.  The stores might describe an earlier operand rather than this call (see
      // visitValueLiteral), so apply those postconditions to both stores.
      try {
        for (S store : List.of(thenStore, elseStore)) {
          S unused = store.copy();
          if (receiverConstant) {
            processConditionalPostconditions(n, method, unboxingTree, store, unused);
          } else {
            processConditionalPostconditions(n, method, unboxingTree, unused, store);
          }
          suppressContractParseErrors = true;
        }
      } finally {
        suppressContractParseErrors = false;
      }
    }

    return new ConditionalTransferResult<>(
        finishValue(resValue, thenStore, elseStore), thenStore, elseStore, exceptionalStores);
  }

  /**
   * The transfer function for a boxing call that the CFG builder inserted, such as {@code
   * Boolean.valueOf(isNonNull(x))}, whose input has a then-store and an else-store. Such a call has
   * no side effects, and its result equals its argument. Therefore, the call keeps the stores of
   * its argument, including the separate then-store and else-store. For a {@code boolean} argument,
   * those hold the facts that are true when the argument is true or false, respectively; for
   * example, {@code return x != null;} in a method that returns {@code Boolean} can satisfy a
   * conditional postcondition such as {@code @EnsuresNonNullIf}.
   *
   * <p>The result has the same value as in {@link #visitMethodInvocation}; see {@link
   * #getBoxingCallValue}. As there, the call's postconditions and conditional postconditions are
   * processed, in both stores.
   *
   * <p>There is no whole-program inference, because the boxing method is a JDK method of a boxed
   * primitive type.
   *
   * @param n a boxing call
   * @param in the transfer input, which has a then-store and an else-store
   * @return the transfer result for {@code n}
   */
  private TransferResult<V, S> visitBoxingCall(MethodInvocationNode n, TransferInput<V, S> in) {
    ExecutableElement method = n.getTarget().getMethod();
    ExpressionTree boxingTree = n.getTree();

    S thenStore = in.getThenStore();
    S elseStore = in.getElseStore();

    V factoryValue;
    if (boxingTree != null) {
      factoryValue = getValueFromFactory(boxingTree, n);
    } else if (n.getIterableExpression() == null) {
      // A boxing call without a tree, in a custom CFG.  As in visitMethodInvocation, use the
      // declared return type of the boxing method.
      factoryValue =
          analysis.createAbstractValue(
              analysis.atypeFactory.getAnnotatedType(method).getReturnType());
    } else {
      factoryValue = null;
    }
    V thenStoreValue = thenStore.getValue(n);
    V elseStoreValue = elseStore.getValue(n);
    V storeValue =
        (thenStoreValue == null || elseStoreValue == null)
            ? null
            : thenStoreValue.leastUpperBound(elseStoreValue);
    V resValue = getBoxingCallValue(n, in, factoryValue, storeValue);

    // As in visitUnboxingCall, do not store the adapted value `resValue`:  a later conversion of
    // the same value would read it from the store and adapt it again, and a later explicit call
    // such as `Boolean.valueOf(b)` would get the adapted value.  Instead, store in each store the
    // unadapted value for that store, so that a postcondition about the call, such as one about
    // `Boolean.valueOf(#1)`, can read it.  For the boxing of an enhanced for loop's element,
    // `factoryValue` is the element before boxing, which is not the call's value, so keep just the
    // store's value.
    boolean factoryValueIsCallValue = n.getIterableExpression() == null;
    JavaExpression callExpr = JavaExpression.fromNode(n);
    thenStore.replaceValue(
        callExpr,
        factoryValueIsCallValue ? moreSpecificValue(factoryValue, thenStoreValue) : thenStoreValue);
    elseStore.replaceValue(
        callExpr,
        factoryValueIsCallValue ? moreSpecificValue(factoryValue, elseStoreValue) : elseStoreValue);

    // add new information based on postcondition and conditional postcondition
    // As in visitUnboxingCall, report a contract that does not parse only on the first pass over
    // it, so that the error is reported once.
    processPostconditions(n, thenStore, method, boxingTree);
    suppressContractParseErrors = true;
    try {
      processPostconditions(n, elseStore, method, boxingTree);
    } finally {
      suppressContractParseErrors = false;
    }
    processConditionalPostconditions(n, method, boxingTree, thenStore, elseStore);

    return new ConditionalTransferResult<>(
        finishValue(resValue, thenStore, elseStore), thenStore, elseStore);
  }

  /**
   * Returns the abstract value of a boxing call that the CFG builder inserted, such as {@code
   * Integer.valueOf(x)}.
   *
   * <p>{@code factoryValue} comes from the declared return type of {@code valueOf()}, which lacks
   * the qualifiers of {@code x}. So the result also uses the qualifiers of {@code x}, the value
   * being boxed. Where the two are incomparable, the qualifier of {@code x} wins.
   *
   * <p>{@code factoryValue} and {@code storeValue} are adapted by {@link #getBoxedValue} too, so
   * that their qualifiers cannot override the qualifiers that {@link
   * AnnotatedTypeFactory#getBoxedAnnotations} gives the boxed value. For the boxing of an enhanced
   * for loop's element, {@code factoryValue} is the element before boxing. Otherwise, {@code
   * factoryValue} is the declared return type of the boxing method, and {@code storeValue} is the
   * value of an explicit call such as {@code Integer.valueOf(x)}, which has the same key in the
   * store.
   *
   * @param n a boxing call
   * @param in the transfer input
   * @param factoryValue the value of {@code n} from the type factory, or null
   * @param storeValue the value of {@code n} in the store, or null
   * @return the abstract value of {@code n}
   */
  private @Nullable V getBoxingCallValue(
      MethodInvocationNode n,
      TransferInput<V, S> in,
      @Nullable V factoryValue,
      @Nullable V storeValue) {
    V operandValue = in.getValueOfSubNode(n.getArgument(0));
    // In each hierarchy that `getBoxedAnnotations` omits, the boxed value has the qualifier of
    // `fallback`.
    // For the boxing of an enhanced for loop's element, as in `for (Integer x : anIntArray)`,
    // `factoryValue` is the type of the element before boxing, such as `@Interned int`, so it is
    // no fallback; use the store's value.
    V fallback =
        (n.getIterableExpression() != null)
            ? storeValue
            : moreSpecificValue(factoryValue, storeValue);
    if (fallback == null) {
      // Neither the type factory nor the store supplies a fallback, as for an enhanced for loop.
      // Use the declared return type of the boxing method.
      ExecutableElement method = n.getTarget().getMethod();
      fallback =
          analysis.createAbstractValue(
              analysis.atypeFactory.getAnnotatedType(method).getReturnType());
    }
    V resValue =
        moreSpecificValue(
            getBoxedValue(n.getType(), factoryValue, fallback),
            getBoxedValue(n.getType(), storeValue, fallback));
    // If the adapted `factoryValue` and `storeValue` exist, their qualifiers complete the adapted
    // operand value.  Otherwise, `fallback` does.
    return moreSpecificValue(
        getBoxedValue(n.getType(), operandValue, resValue != null ? resValue : fallback), resValue);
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
        refineBindingVariable(store, bindingExpr, componentType);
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
        return new RegularTransferResult<>(result.getResultValue(), store);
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
      return new RegularTransferResult<>(result.getResultValue(), store);
    }

    // The facts below hold only when the instanceof is true.
    S thenStore = store;
    S elseStore = store.copy();
    if (bindingVar != null && !bindingVarAnnos.isEmpty()) {
      refineBindingVariable(thenStore, JavaExpression.fromNode(bindingVar), bindingVarAnnos);
    }
    if (!expAnnos.isEmpty()) {
      JavaExpression expr = JavaExpression.fromNode(node.getOperand());
      for (AnnotationMirror anno : expAnnos) {
        thenStore.insertOrRefine(expr, anno);
      }
    }
    return new ConditionalTransferResult<>(result.getResultValue(), thenStore, elseStore);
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
        if (suppressContractParseErrors) {
          // An earlier pass over the same contracts for the same invocation reported the error.
          continue;
        }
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
    TransferResult<V, S> lubResult = null;
    // Case operands are the case constants. For example, A, B and C in case A, B, C:.
    // This method refines the type of the selector expression and the synthetic variable that
    // represents the selector expression to the type of the case constant if it is more
    // precise.
    // If there are multiple case constants then a new store is created for each case constant
    // and then they are lubbed. This method returns the lubbed result.
    for (Node caseOperand : n.getCaseOperands()) {
      TransferResult<V, S> result =
          new ConditionalTransferResult<>(
              finishValue(null, store), in.getThenStore().copy(), in.getElseStore().copy(), false);
      V caseValue = in.getValueOfSubNode(caseOperand);
      AssignmentNode assign = n.getSwitchOperand();
      V switchValue = store.getValue(JavaExpression.fromNode(assign.getTarget()));
      result =
          strengthenAnnotationOfEqualTo(
              result, caseOperand, assign.getExpression(), caseValue, switchValue, false);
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
    return lubResult;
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
    // The last case of an exhaustive switch has no CaseNode, so refine here instead.
    ExpressionTree selector = getSelectorOfCaseLabelBindingVariable(n.getTree());
    if (selector != null) {
      refineCaseLabelBindingVariable(store, n.getTree(), selector);
    }
    return new RegularTransferResult<>(finishValue(null, store), store);
  }

  /**
   * Refines, in {@code store}, the binding variable {@code varTree} of a type pattern in a case
   * label as {@link #refineBindingVariable} does, using the type of {@code selector}, the selector
   * expression of the switch.
   *
   * @param store the store to refine; side-effected by this method
   * @param varTree the binding variable of a type pattern that is a case label
   * @param selector the selector expression of the switch whose case label declares {@code varTree}
   */
  protected void refineCaseLabelBindingVariable(
      S store, VariableTree varTree, ExpressionTree selector) {
    JavaExpression bindingExpr = JavaExpression.fromVariableTree(varTree);
    AnnotatedTypeMirror selectorType = analysis.atypeFactory.getAnnotatedType(selector);
    refineBindingVariable(store, bindingExpr, selectorType);
  }

  /**
   * Refines the binding variable {@code bindingExpr} of a type pattern by the qualifiers of {@code
   * matchedType}, the type of the value that the pattern is matched against. For example, in
   *
   * <pre>{@code
   * if (o instanceof String s) ...
   * switch (o) { case String s -> ... }
   * }</pre>
   *
   * {@code bindingExpr} is {@code s} and {@code matchedType} is the type of {@code o}. This method
   * refines {@code s} as if it were assigned a cast of {@code o}, as in {@code String s = (String)
   * o;}: {@code s} gets each qualifier of the type of {@code o}, except that a qualifier that is
   * not a subtype of the qualifier upper bound of {@code String} is replaced by that bound. For
   * example, in the Interning Checker every {@code Class} is {@code @Interned}, so in {@code o
   * instanceof Class<?> c}, {@code c} is {@code @Interned} even if {@code o} is not.
   *
   * @param store the store to refine; side-effected by this method
   * @param bindingExpr the binding variable of a type pattern
   * @param matchedType the type of the value that the type pattern is matched against
   */
  protected void refineBindingVariable(
      S store, JavaExpression bindingExpr, AnnotatedTypeMirror matchedType) {
    refineBindingVariable(store, bindingExpr, matchedType.getAnnotations());
  }

  /**
   * Refines the binding variable {@code bindingExpr} of a type pattern to {@code annos}, except
   * that a qualifier that is not a subtype of the qualifier upper bound of the binding variable's
   * type is replaced by that bound.
   *
   * @param store the store to refine; side-effected by this method
   * @param bindingExpr the binding variable of a type pattern
   * @param annos the qualifiers to which to refine {@code bindingExpr}
   */
  protected void refineBindingVariable(
      S store, JavaExpression bindingExpr, AnnotationMirrorSet annos) {
    AnnotationMirrorSet limitedAnnos =
        analysis.atypeFactory.getQualifierUpperBounds().limitToBound(bindingExpr.getType(), annos);
    for (AnnotationMirror anno : limitedAnnos) {
      store.insertOrRefine(bindingExpr, anno);
    }
  }

  /**
   * If {@code varTree} is the binding variable of a type pattern that is a case label, returns the
   * selector expression of the switch. Otherwise, returns null.
   *
   * @param varTree a variable declaration
   * @return the selector expression of the switch whose case label declares {@code varTree}, or
   *     null
   */
  private @Nullable ExpressionTree getSelectorOfCaseLabelBindingVariable(VariableTree varTree) {
    VariableElement elt = TreeUtils.elementFromDeclaration(varTree);
    if (elt == null || elt.getKind() != ElementKind.BINDING_VARIABLE) {
      return null;
    }
    TreePath path = analysis.atypeFactory.getPath(varTree);
    if (path == null) {
      return null;
    }
    TreePath labelPath = path.getParentPath().getParentPath();
    if (!PatternCaseLabelUtils.isPatternCaseLabelTree(labelPath.getLeaf())) {
      return null;
    }
    return TreePathUtil.switchSelectorOfCaseLabel(labelPath);
  }

  @Override
  public TransferResult<V, S> visitWideningConversion(
      WideningConversionNode n, TransferInput<V, S> p) {
    TransferResult<V, S> result = super.visitWideningConversion(n, p);
    // Combine annotations from the operand with the wide type
    V operandValue = p.getValueOfSubNode(n.getOperand());
    V widenedValue = getWidenedValue(n.getType(), operandValue);
    result.setResultValue(finishValueWithStoresOf(widenedValue, result));
    return result;
  }

  /**
   * Returns {@code value}, as modified by {@link #finishValue(CFAbstractValue,CFAbstractStore)} or
   * {@link #finishValue(CFAbstractValue,CFAbstractStore,CFAbstractStore)}, given the store or
   * stores of {@code result}. Use this method when {@code value} will replace the value in {@code
   * result}, because a later node, such as a lambda result, might use the replacement without
   * calling {@code finishValue} on it.
   *
   * @param value a value to possibly modify
   * @param result the transfer result whose store or stores to pass to {@code finishValue}
   * @return the possibly-modified value
   */
  private @Nullable V finishValueWithStoresOf(@Nullable V value, TransferResult<V, S> result) {
    if (result.containsTwoStores()) {
      return finishValue(value, result.getThenStore(), result.getElseStore());
    } else {
      return finishValue(value, result.getRegularStore());
    }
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
    result.setResultValue(finishValueWithStoresOf(narrowedValue, result));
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
