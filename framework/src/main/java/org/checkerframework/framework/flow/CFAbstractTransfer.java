package org.checkerframework.framework.flow;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Symbol.ClassSymbol;
import com.sun.tools.javac.code.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.UnionType;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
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
import org.checkerframework.dataflow.expression.ArrayCreation;
import org.checkerframework.dataflow.expression.BinaryOperation;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.FormalParameter;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.UnaryOperation;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.dataflow.expression.ValueLiteral;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.util.NodeUtils;
import org.checkerframework.dataflow.util.PurityChecker;
import org.checkerframework.dataflow.util.PurityKind;
import org.checkerframework.dataflow.util.PurityUtils;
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
import org.checkerframework.framework.util.dependenttypes.DependentTypesError;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TreeUtilsAfterJava17.CaseUtils;
import org.checkerframework.javacutil.TreeUtilsAfterJava17.PatternCaseLabelUtils;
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

  /** The method {@code Object.toString()}, which a string conversion calls. */
  private final ExecutableElement objectToString;

  /** The type {@code String}. */
  private final TypeMirror stringType;

  /**
   * The method {@code String.length()}, whose result depends only on its receiver, because a {@code
   * String} is immutable.
   */
  private final ExecutableElement stringLength;

  /**
   * The method {@code String.charAt(int)}, whose result depends only on its receiver and argument,
   * because a {@code String} is immutable.
   */
  private final ExecutableElement stringCharAt;

  /**
   * The method {@code String.indexOf(int)}, whose result depends only on its receiver and argument,
   * because a {@code String} is immutable.
   */
  private final ExecutableElement stringIndexOfInt;

  /**
   * The method {@code java.lang.reflect.Array.getLength(Object)}, whose result depends only on its
   * argument, because the length of an array is immutable.
   */
  private final ExecutableElement arrayGetLength;

  /**
   * True if every method is assumed to be side-effect-free, as with {@code -AassumeSideEffectFree}
   * or {@code -AassumePure}. This applies even to a method that is called implicitly and is not
   * known statically, such as {@code iterator()} in an enhanced {@code for} loop.
   */
  private final boolean assumeSideEffectFree;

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
    this.objectToString = TreeUtils.getMethod("java.lang.Object", "toString", 0, analysis.getEnv());
    this.stringType =
        TypesUtils.typeFromClass(
            String.class, analysis.getTypes(), analysis.getEnv().getElementUtils());
    this.stringLength = TreeUtils.getMethod("java.lang.String", "length", 0, analysis.getEnv());
    this.stringCharAt = TreeUtils.getMethod("java.lang.String", "charAt", 1, analysis.getEnv());
    this.stringIndexOfInt =
        TreeUtils.getMethod("java.lang.String", "indexOf", analysis.getEnv(), "int");
    this.arrayGetLength =
        TreeUtils.getMethod("java.lang.reflect.Array", "getLength", 1, analysis.getEnv());
    this.assumeSideEffectFree =
        analysis.checker.hasOption("assumeSideEffectFree")
            || analysis.checker.hasOption("assumePure");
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
   * @param variable the variable that the assignment assigns, or null for an array element
   * @param path the path to the assignment, or null if it is not known
   */
  private record AssignedVariable(@Nullable VariableElement variable, @Nullable TreePath path) {}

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
   * that might name a local variable, field, or array element that the code in which {@code
   * variable} is declared, or code that encloses it, assigns (see {@link #declaringScopes} and
   * {@link #variablesAssignedInScope}). Returns null if no informative value remains (see {@link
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
   * DependentTypesHelper#mightName(String, VariableElement, TreePath)}). An exception is an
   * assignment of an array element in a class that is nested within the class in which the facts
   * are written: {@code mightName} parses a fact there, but does not rely on the meaning of {@code
   * this}.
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
        boolean inFactsClass =
            isWithin(scope, captureClass == null ? declaringClass : captureClass);
        List<AssignedVariable> withoutPaths = new ArrayList<>(assigned.size());
        for (AssignedVariable a : assigned) {
          boolean keepPath = a.variable() == null && inFactsClass;
          withoutPaths.add(keepPath ? a : new AssignedVariable(a.variable(), null));
        }
        assigned = withoutPaths;
      }
      result = withoutFactsNaming(result, assigned);
      if (result == null) {
        return null;
      }
    }
    return result;
  }

  /**
   * Returns true if {@code tree} is within {@code classTree}. Returns false if that is not known.
   *
   * @param tree a tree
   * @param classTree a class, or null if it is not known
   * @return true if {@code tree} is within {@code classTree}
   */
  @SuppressWarnings("interning:not.interned") // reference equality of class trees
  private boolean isWithin(Tree tree, @Nullable ClassTree classTree) {
    ClassTree enclosing = enclosingClass(tree);
    while (enclosing != null && enclosing != classTree) {
      TreePath path = analysis.getTypeFactory().getPath(enclosing);
      TreePath parent = path == null ? null : path.getParentPath();
      enclosing = parent == null ? null : TreePathUtil.enclosingClass(parent);
    }
    return enclosing != null;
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
   * Returns the local variables, fields, and array elements that evaluating {@code scope}, or a
   * lambda expression within it, assigns. The result represents each assigned array element by an
   * {@link AssignedVariable} whose {@code variable} is null (see {@link
   * DependentTypesHelper#assignsVariableThat(java.util.function.BiPredicate, Tree, boolean)}). A
   * lambda expression within {@code scope} might run at any time while the code of {@code scope}
   * runs, or afterward. The result omits final and effectively final local variables, such as a
   * blank final local variable that is assigned once after its declaration: that assignment
   * precedes every use of the variable, so it does not change the binding that a fact about the
   * variable describes.
   *
   * @param scope the body of a method, lambda expression, or initializer
   * @return the local variables, other than final and effectively final ones, the fields, and the
   *     array elements that evaluating {@code scope}, or a lambda expression within it, assigns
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
              // A final or effectively final local variable is assigned only once, as `m` is in
              // `final Map<K, V> m; m = Map.of();`, and that assignment precedes every use of the
              // variable, so it precedes every fact that names the variable.  It does not change
              // the binding that such a fact describes.
              // `variable` is null for an array element.
              if (variable == null
                  || variable.getKind().isField()
                  || !ElementUtils.isEffectivelyFinal(variable)) {
                result.add(new AssignedVariable(variable, path));
              }
              return false;
            },
            scope,
            true);
    variablesAssignedInCache.put(scope, result);
    return result;
  }

  /**
   * Returns the local variables, fields, and array elements that evaluating one of {@code nodes}
   * assigns. The result represents each assigned array element by an {@link AssignedVariable} whose
   * {@code variable} is null (see {@link
   * DependentTypesHelper#assignsVariableThat(java.util.function.BiPredicate, Node...)}).
   *
   * @param nodes nodes, possibly assignment nodes
   * @return the local variables, fields, and array elements that evaluating one of {@code nodes}
   *     assigns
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
          finishValue(value, thenStore, elseStore), thenStore, elseStore);
    } else {
      S store = in.getRegularStore();
      return new RegularTransferResult<>(finishValue(value, store), store);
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
   * <p>An overriding method that inserts a new type for {@code secondNode} into the store should do
   * so by calling {@link #insertValueForNodesWithValueOf}. It inserts the new type for each node in
   * the result of {@link #nodesWithValueOf nodesWithValueOf(secondNode)}, which omits each node
   * that might not have the value of {@code secondNode} when the comparison completes.
   *
   * <p>This method does nothing if {@code firstValue} might not hold for the value of {@code
   * firstNode} when the comparison completes. That is possible if side effects unrefine aliases
   * (see {@link GenericAnnotatedTypeFactory#sideEffectsUnrefineAliases}), as in {@code a == (b =
   * clear(a))}.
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
      if (valueToInsert != null
          && !valueToInsert.equals(secondValue)
          && hasRefinableSide(secondNode)
          && !abstractValueMayChangeBeforeComparison(firstNode)) {
        // `valueToInsert` describes the value of `firstNode` when it was evaluated. It does not
        // name a variable that an operand assigns, but it might mention an expression that might
        // otherwise change before the comparison completes, as `this.arr` does in `limit == (j =
        // resetArr())` if `limit` is `@LTLengthOf("this.arr")` and `resetArr()` assigns
        // `this.arr`. Then it might not hold for `secondNode` afterward.
        if (containsExpressionChangedBeforeComparisonCompletes(
            valueToInsert.getAnnotations(), firstNode)) {
          return res;
        }
        S thenStore = res.getThenStore();
        S elseStore = res.getElseStore();
        insertValueForNodesWithValueOf(
            notEqualTo ? elseStore : thenStore, secondNode, valueToInsert, firstNode, secondNode);
        res = new ConditionalTransferResult<>(res.getResultValue(), thenStore, elseStore);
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
   * k} in {@code (rows[k] = f(k = 1)) == saved} (see {@link
   * DependentTypesHelper#mightChangeSelector}), or if the other operand might reassign it.
   *
   * @param part a part of {@code firstNode} or {@code secondNode} (see {@link #nodesWithValueOf})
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
    if (!(partExpr instanceof LocalVariable
        || partExpr instanceof FieldAccess
        || partExpr instanceof ArrayAccess)) {
      return true;
    }
    // `part` is the target of an assignment within one operand.
    boolean inFirst = containsNode(firstNode, part);
    Node ownOperand = inFirst ? firstNode : secondNode;
    Node otherOperand = inFirst ? secondNode : firstNode;
    // Examine the expressions that determine which variable or element `part` denotes.
    if (dependentTypesHelper.mightChangeSelector(partExpr, ownOperand, otherOperand)) {
      return true;
    }
    // The other operand might reassign the target after the comparison has read it.
    return dependentTypesHelper.mightNameVariableAssignedIn(partExpr.toString(), otherOperand);
  }

  /**
   * Returns true if {@code part} is {@code operand} itself or, if {@code operand} is an assignment,
   * the target of an assignment in {@code operand}'s chain of nested assignments or the rhs of the
   * innermost one.
   *
   * @param operand a node, possibly an assignment node
   * @param part a node
   * @return true if {@code part} is a part of {@code operand}
   */
  @SuppressWarnings("interning:not.interned") // reference equality of nodes
  private static boolean containsNode(Node operand, Node part) {
    Node n = operand;
    while (n instanceof AssignmentNode assignment) {
      if (assignment.getTarget() == part) {
        return true;
      }
      n = assignment.getExpression();
    }
    return n == part;
  }

  /**
   * Returns true if the abstract value that the given operand of a comparison had when it was
   * evaluated might not hold for the value it denotes when the comparison completes. This is
   * possible only if side effects unrefine aliases (see {@link
   * GenericAnnotatedTypeFactory#sideEffectsUnrefineAliases}): then a call that is evaluated after
   * the operand and before the comparison completes might change the abstract value of the object
   * that the operand denotes, as in {@code a == (b = clear(a))}. That is so for any form of
   * operand, even a call such as {@code nonEmptyList()} whose receiver and arguments cannot change,
   * because the object that it returns might be one that the later call modifies. So might a write
   * to a field or an array element of that object, as in {@code a == (b = ((a.count = 0) == 0 ? c :
   * c))}. A write that reassigns a variable, field, or array element does not matter if the object
   * that holds it cannot be the object that the operand evaluated to, because it does not change
   * that object; nor does a call that side-effects only such locations, of primitive or immutable
   * type (see {@link WrittenLocations#mayModifyObject}).
   *
   * @param node an operand of a comparison, possibly an assignment
   * @return true if the abstract value of {@code node} might not hold for its value when the
   *     comparison completes
   */
  private boolean abstractValueMayChangeBeforeComparison(Node node) {
    if (!analysis.atypeFactory.sideEffectsUnrefineAliases) {
      return false;
    }
    analysis.clearRootDependentCachesIfRootChanged();
    Boolean result = analysis.abstractValueMayChangeBeforeComparisonCache.get(node);
    if (result == null) {
      // The value of an assignment or a cast is the object that its operand evaluated to.  The
      // writes after that evaluation include the write of the assignment itself, as in `(p.marker =
      // a) == b`, which might modify the object that `a` denotes if `p` might be that object.
      Node source = node;
      while (true) {
        if (source instanceof AssignmentNode assignment) {
          source = assignment.getExpression();
        } else if (source instanceof TypeCastNode cast) {
          source = cast.getOperand();
        } else {
          break;
        }
      }
      result =
          mayBeMutable(node.getType())
              && locationsWrittenUntilComparison(source, null)
                  .mayModifyObject(JavaExpression.fromNode(source));
      analysis.abstractValueMayChangeBeforeComparisonCache.put(node, result);
    }
    return result;
  }

  /**
   * Returns true if a value of the given type might be a mutable object: that is, if the type is
   * neither a primitive type, nor the null type, nor an immutable type such as {@code String} or
   * {@code Integer} (see {@link #isImmutableWithSubtypes}).
   *
   * @param type a type
   * @return true if a value of {@code type} might be a mutable object
   */
  private static boolean mayBeMutable(TypeMirror type) {
    return !type.getKind().isPrimitive()
        && type.getKind() != TypeKind.NULL
        && !isImmutableWithSubtypes(type);
  }

  /**
   * Returns true if every value of the given type is immutable: if the type is a primitive type, or
   * an immutable JDK type (see {@link TypesUtils#isImmutableTypeInJdk}) that is a final class, such
   * as {@code String} or {@code Integer}. Returns false for an immutable JDK class that is not
   * final, such as {@code BigInteger}: a value of that type might belong to a mutable subclass.
   *
   * <p>Also returns true for a type variable or an intersection type whose bound is such a type,
   * such as {@code T extends String}: because the bound is final, every value of the type is a
   * value of the bound.
   *
   * @param type a type
   * @return true if every value of {@code type} is immutable
   */
  /*package-private*/ static boolean isImmutableWithSubtypes(TypeMirror type) {
    if (type.getKind().isPrimitive()) {
      return true;
    }
    if (type.getKind() == TypeKind.TYPEVAR) {
      return isImmutableWithSubtypes(((TypeVariable) type).getUpperBound());
    }
    if (type.getKind() == TypeKind.INTERSECTION) {
      for (TypeMirror bound : ((IntersectionType) type).getBounds()) {
        if (isImmutableWithSubtypes(bound)) {
          return true;
        }
      }
      return false;
    }
    return type.getKind() == TypeKind.DECLARED
        && TypesUtils.isImmutableTypeInJdk(type)
        && ((DeclaredType) type).asElement().getModifiers().contains(Modifier.FINAL);
  }

  /**
   * Returns true if a value of the given type reaches no mutable object other than itself, as for
   * an {@code int[]}. A call that side-effects such a value cannot write a location of any other
   * object. See {@link WrittenLocations#reachesNoOtherMutableObject}.
   *
   * @param type the type of an expression that a call side-effects
   * @return true if a value of {@code type} reaches no mutable object other than itself
   */
  /*package-private*/ final boolean reachesNoOtherMutableObject(TypeMirror type) {
    return new WrittenLocations().reachesNoOtherMutableObject(type);
  }

  /**
   * Returns true if a call that evaluating one of {@code nodes} performs might change the value of
   * {@code expr}. For example, a call to a method that is not side-effect-free might change the
   * value of {@code this.f}, unless {@code f} is final, but not the value of a local variable. A
   * call to a method that has a {@code @SideEffectsOnly} annotation changes only the values that
   * the annotation permits. The calls include implicit ones, such as those of string conversions.
   *
   * <p>This method ignores the assignments in {@code nodes}; for those, see {@link
   * DependentTypesHelper#mightNameVariableAssignedIn(String, Node...)}, which ignores calls. This
   * method is conservative: it does not consider whether a call is evaluated before or after {@code
   * expr}.
   *
   * @param expr an expression
   * @param nodes nodes, such as the operands of a comparison
   * @return true if a call within one of {@code nodes} might change the value of {@code expr}
   */
  protected final boolean mightBeChangedByCallIn(JavaExpression expr, Node... nodes) {
    WrittenLocations written = new WrittenLocations();
    for (Node node : nodes) {
      Tree tree = node.getTree();
      if (tree != null) {
        written.scan(tree, null);
      }
    }
    // Retain only the writes that calls perform.
    written.locals.clear();
    written.fields.clear();
    written.arrayElements.clear();
    // `contentsMayChange` returns true for some expressions, such as array creations, even if there
    // are no writes.
    return written.mayWriteHeap() && written.contentsMayChange(expr, false);
  }

  /**
   * Returns the nodes that have the value of the given node when the comparison that contains the
   * node completes. The comparison is a binary comparison such as {@code ==} or {@code <}, and the
   * caller refines each node in the result according to the outcome of the comparison.
   *
   * <p>If {@code node} is an assignment or a value-preserving cast (one that does not change the
   * value of its operand; see {@link #isValuePreservingCast}), the candidates are its sides (see
   * {@link #sidesOfAssignment}). For example, the sides of {@code a = b = c}, which is parsed as
   * {@code a = (b = c)}, are {@code a}, {@code b}, and {@code c}, and the sides of {@code (String)
   * (s = t)} are the cast, {@code s}, and {@code t}. Otherwise, the only candidate is {@code node}
   * itself. A widening conversion that does not change the value of its operand (see {@link
   * #isValuePreservingConversion}), such as the binary numeric promotion of {@code (int) s} in
   * {@code (int) s == 5L}, is looked through: the candidate is its operand, such as {@code (int)
   * s}. To test whether the result contains {@code node} itself, use {@link
   * #keepsValueUntilComparisonCompletes}. There is no candidate if {@code node} is (after looking
   * through value-preserving widening conversions) a conversion that might change the value of its
   * operand, such as the binary numeric promotion of {@code i} in {@code i == 16_777_216f}: {@link
   * JavaExpression#fromNode} ignores the conversion, so the expression for the conversion is its
   * operand, which might have a different value.
   *
   * <p>The result omits each candidate that a store can hold a value for (see {@link
   * CFAbstractStore#canInsertJavaExpression}), or that is a unary or binary operation, and that,
   * when the comparison completes, might have a different value than {@code node} had when it was
   * evaluated. (A client such as the SameLen Checker can relate an operation such as {@code "x" +
   * i} to other expressions, even though no store holds a value for it.) A candidate's value can
   * change when code that is evaluated after the candidate writes a variable, field, or array
   * element that the candidate reads. That code is the rest of the assignment; the code in the
   * enclosing expressions that is evaluated after {@code node} and before the comparison completes,
   * such as the right operand of the comparison if {@code node} is in its left operand; and, if
   * {@code node} is not an assignment, the code in the subexpressions of {@code node}, such as the
   * call to {@code f()} in {@code i + f()} or {@code a[f()]}, except the qualifier of a static
   * field access or static method call, which is evaluated before the field or method reads
   * anything, as {@code qualify()} is in {@code qualify().f} and in {@code qualify().holder.item}
   * for a static field {@code holder} and in {@code qualify().items[0]} for a static field {@code
   * items}. The writes that a candidate performs itself, such as those of the call in {@code
   * x.g()}, precede its value, and so do the writes of a call that is the innermost receiver of a
   * chain of field accesses and array accesses, such as {@code holder()} in {@code holder().item}
   * and {@code s.array()} in {@code s.array()[0]}. So the result omits a candidate that is {@code
   * node} or the rhs of the innermost assignment because of them only if they might write a
   * variable, field, or array element that an operand of the candidate or of the call reads, or an
   * index of the chain, as when the call in {@code x.g()} writes {@code x}: a later evaluation of
   * {@code x.g()} reads {@code x} again. For example:
   *
   * <ul>
   *   <li>The result for {@code n = n.next} is just {@code n}, because after the assignment {@code
   *       n.next} is a field of a different object. Likewise, the result for {@code n.next = (n =
   *       o).other} omits {@code n.next}.
   *   <li>The result for the left operand of {@code n.next == o} is {@code n.next}, but the result
   *       for the left operand of {@code n.next == (n = o)} is empty, because {@code n = o} is
   *       evaluated after {@code n.next}.
   *   <li>The result for {@code a[i = 0] = b[i]} contains {@code b[i]}, because {@code i = 0} is
   *       evaluated before {@code b[i]}.
   * </ul>
   *
   * A method call, object creation, string conversion (which calls {@code toString()}), or record
   * pattern (which calls record component accessors) might write any field or array element, unless
   * the method or constructor is side-effect-free (see {@link
   * AnnotatedTypeFactory#isSideEffectFree}). A call to a method that has a {@code @SideEffectsOnly}
   * annotation writes only what the store discards for the call (see {@link
   * CFAbstractStore#updateForMethodCall}). The result omits a field that such a call might write
   * even when the store would keep the field's refinement across the call, as it does for a
   * refinement to the target of a monotonic qualifier (see {@link
   * org.checkerframework.framework.qual.MonotonicQualifier}): whether the store keeps a refinement
   * depends on the refined value, which this method does not know. {@link
   * #insertValueForNodesWithValueOf} inserts such a refinement where the store would keep it.
   *
   * <p>A node that is neither an assignment nor a value-preserving cast is a candidate even if it
   * contains an assignment, as in {@code x + (x = 1)}. {@link JavaExpression#fromNode} converts
   * such a node to an expression that contains {@link Unknown}, which no store holds a value for.
   *
   * <p>Clients must not modify the result, which is cached.
   *
   * <p>{@link #insertValueForNodesWithValueOf} and {@link #hasRefinableSide} do not call this
   * method, so an override of this method does not affect them.
   *
   * @param node a node in an operand of a comparison, possibly an assignment or a cast
   * @return the nodes that have the value of {@code node} when the comparison completes: the sides
   *     of {@code node} if it is an assignment or a value-preserving cast, none if it is a
   *     conversion that might change the value, and otherwise {@code node} itself (without any
   *     value-preserving widening conversions that wrap it), except for those that might have a
   *     different value by then
   */
  protected List<Node> nodesWithValueOf(Node node) {
    return nodesWithValueOfResult(node).sides();
  }

  /**
   * The result of {@link #nodesWithValueOf}, together with the fields that it omits only because a
   * call might write them.
   *
   * @param sides the result of {@link #nodesWithValueOf}
   * @param fieldsWrittenByCalls the nodes that the result of {@link #nodesWithValueOf} omits only
   *     because a call that is not side-effect-free, and that is evaluated after the node and
   *     before the comparison completes, might write the field that the node denotes; each converts
   *     to a {@link FieldAccess}
   */
  record NodesWithValueOfResult(List<Node> sides, List<Node> fieldsWrittenByCalls) {}

  /**
   * Returns the result of {@link #nodesWithValueOf}, together with the fields that it omits only
   * because a call might write them.
   *
   * <p>Clients must not modify the result, which is cached.
   *
   * @param node a node in an operand of a comparison, possibly an assignment or a cast
   * @return the result of {@link #nodesWithValueOf} for {@code node}, and the fields that it omits
   *     only because a call might write them
   */
  private NodesWithValueOfResult nodesWithValueOfResult(Node node) {
    analysis.clearRootDependentCachesIfRootChanged();
    NodesWithValueOfResult result = analysis.nodesWithValueOfCache.get(node);
    if (result == null) {
      result = computeNodesWithValueOf(node, null);
      analysis.nodesWithValueOfCache.put(node, result);
    }
    return result;
  }

  /**
   * Returns the nodes that have the value of the given node immediately after it is evaluated. This
   * is like {@link #nodesWithValueOf}, but it ignores the code that is evaluated after {@code
   * node}, such as the later arguments of an enclosing method call. A client that refines nodes at
   * the point where {@code node} is evaluated, as the Nullness Checker refines the receiver of a
   * field access or method access, can use this method. The dataflow analysis accounts for the code
   * that is evaluated afterward. For example, after {@code ((String) o).length()} in {@code
   * sink(((String) o).length(), o.hashCode(), o = null)}, {@code o} is non-null until the third
   * argument assigns it.
   *
   * <p>The result still omits each side of an assignment whose value the rest of the assignment
   * might change (see {@link #sidesOfAssignment}), such as {@code n.next} in {@code n.next = (n =
   * o)}.
   *
   * @param node a node, possibly an assignment or a cast
   * @return the nodes that have the value of {@code node} immediately after it is evaluated: the
   *     sides of {@code node} if it is an assignment or a value-preserving cast, none if it is a
   *     conversion that might change the value, and otherwise {@code node} itself
   */
  protected List<Node> nodesWithValueOfWhereEvaluated(Node node) {
    Node unwrapped = node;
    while (unwrapped instanceof WideningConversionNode widening
        && isValuePreservingConversion(widening)) {
      unwrapped = widening.getOperand();
    }
    if (unwrapped instanceof AssignmentNode
        || (unwrapped instanceof TypeCastNode cast && isValuePreservingCast(cast))) {
      return sidesOfAssignment(unwrapped);
    } else if (unwrapped instanceof WideningConversionNode
        || unwrapped instanceof NarrowingConversionNode) {
      return Collections.emptyList();
    } else {
      return Collections.singletonList(node);
    }
  }

  /**
   * Returns the nodes that have the value of the given node when the given assignment completes.
   * The node is in the right-hand side of the assignment, and the caller refines each node in the
   * result according to a fact that holds when the assignment completes. For example, the Upper
   * Bound Checker relates the operands of the dimension of an array creation to the length of the
   * array that an assignment stores it into.
   *
   * <p>This method is like {@link #nodesWithValueOf}, except that the code that matters is the code
   * that is evaluated after {@code node} and before {@code assignment} completes, including the
   * write of {@code assignment} itself, rather than the code that is evaluated before an enclosing
   * comparison completes. Code that is evaluated after {@code assignment} completes does not
   * matter, because the store accounts for it. For example, in {@code sink(a = new int[i + 1],
   * a[i], i = 0)}, the result for {@code i} contains {@code i}, but in {@code a = new int[i +
   * f()]}, where {@code f()} might write {@code i}, the result for {@code i} is empty.
   *
   * <p>Unlike the result of {@link #nodesWithValueOf}, the result is not cached.
   *
   * @param node a node in the right-hand side of {@code assignment}, possibly an assignment
   * @param assignment an assignment
   * @return the nodes that have the value of {@code node} when {@code assignment} completes: the
   *     sides of {@code node} if it is an assignment, and otherwise {@code node} itself (without
   *     any value-preserving widening conversions that wrap it), except for those that might have a
   *     different value by then
   */
  protected List<Node> nodesWithValueOfWhenAssignmentCompletes(
      Node node, AssignmentNode assignment) {
    analysis.clearRootDependentCachesIfRootChanged();
    return computeNodesWithValueOf(node, assignment).sides();
  }

  /**
   * Takes a node, and either returns the node itself again (as a singleton list), or if the node is
   * an assignment node, returns the lhs and rhs (where splitAssignments is applied recursively to
   * the rhs -- that is, it is possible that the rhs does not appear in the result, but rather its
   * lhs and rhs do).
   *
   * <p>The result is purely structural: it may contain a node that does not have the value of
   * {@code node} when an enclosing comparison completes, such as {@code a[i]} in {@code i = a[i]}.
   * To refine the operands of a comparison, use {@link #nodesWithValueOf} instead.
   *
   * @param node possibly an assignment node
   * @return a list containing all the right- and left-hand sides in the given assignment node; it
   *     contains just the node itself if it is not an assignment
   * @deprecated use {@link #nodesWithValueOf}. This method is final, because the framework does not
   *     call it; override {@link #nodesWithValueOf} instead.
   */
  @Deprecated // 2026-11-13
  @SideEffectFree
  protected final List<Node> splitAssignments(Node node) {
    if (node instanceof AssignmentNode a) {
      List<Node> result = new ArrayList<>(2);
      result.add(a.getTarget());
      result.addAll(splitAssignments(a.getExpression()));
      return result;
    } else {
      return Collections.singletonList(node);
    }
  }

  /**
   * Returns true if {@link #insertValueForNodesWithValueOf} might insert a value for the given
   * node: if a store can hold a value for some node in the result of {@link #nodesWithValueOf}, or
   * for some field that it omits only because a call might write it, and that node is
   * deterministic.
   *
   * @param node a node in an operand of a comparison, possibly an assignment or a cast
   * @return true if {@link #insertValueForNodesWithValueOf} might insert a value for {@code node}
   */
  protected boolean hasRefinableSide(Node node) {
    NodesWithValueOfResult split = nodesWithValueOfResult(node);
    for (List<Node> sides : List.of(split.sides(), split.fieldsWrittenByCalls())) {
      for (Node side : sides) {
        JavaExpression expr = JavaExpression.fromNode(side);
        if (CFAbstractStore.canInsertJavaExpression(expr)
            && expr.isDeterministic(analysis.atypeFactory)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Inserts the given value into the given store for each node that {@link #nodesWithValueOf}
   * returns for the given node. Also inserts a value for each field that {@link #nodesWithValueOf}
   * omits only because a call that is not side-effect-free might write it: the value that the store
   * keeps for the field across such a call (see {@link
   * CFAbstractStore#newFieldValueAfterMethodCall}), such as a refinement to the target of a
   * monotonic qualifier.
   *
   * @param store the store to modify
   * @param node a node in an operand of a comparison, possibly an assignment or a cast
   * @param value the value to insert for each expression that has the value of {@code node}
   */
  protected void insertValueForNodesWithValueOf(S store, Node node, V value) {
    insertValueForNodesWithValueOf(store, node, expr -> value);
  }

  /**
   * Inserts the given annotation into the given store for each node that {@link #nodesWithValueOf}
   * returns for the given node, and for each field that it omits only because a call might write
   * it, as {@link #insertValueForNodesWithValueOf(CFAbstractStore, Node, CFAbstractValue)} does.
   *
   * @param store the store to modify
   * @param node a node in an operand of a comparison, possibly an assignment or a cast
   * @param anno the annotation to insert for each expression that has the value of {@code node}
   */
  protected void insertValueForNodesWithValueOf(S store, Node node, AnnotationMirror anno) {
    insertValueForNodesWithValueOf(
        store, node, expr -> analysis.createSingleAnnotationValue(anno, expr.getType()));
  }

  /**
   * Inserts the given value into the given store for each node that {@link #nodesWithValueOf}
   * returns for the given node, and for each field that it omits only because a call might write
   * it, as {@link #insertValueForNodesWithValueOf(CFAbstractStore, Node, CFAbstractValue)} does;
   * but does not insert it for an expression that, after the comparison of {@code firstNode} and
   * {@code secondNode}, might denote a different value than the one that was compared (see {@link
   * #mightDenoteOtherValueAfter}).
   *
   * @param store the store to modify
   * @param node a node in an operand of a comparison, possibly an assignment or a cast
   * @param value the value to insert for each expression that has the value of {@code node}
   * @param firstNode an operand of the comparison
   * @param secondNode the other operand of the comparison
   */
  protected void insertValueForNodesWithValueOf(
      S store, Node node, V value, Node firstNode, Node secondNode) {
    insertValueForNodesWithValueOf(
        store,
        node,
        expr -> value,
        (part, partExpr) -> !mightDenoteOtherValueAfter(part, partExpr, firstNode, secondNode));
  }

  /**
   * Inserts the given annotation into the given store for each node that {@link #nodesWithValueOf}
   * returns for the given node, and for each field that it omits only because a call might write
   * it, except for an expression that might denote a different value after the comparison, as
   * {@link #insertValueForNodesWithValueOf(CFAbstractStore, Node, CFAbstractValue, Node, Node)}
   * does.
   *
   * @param store the store to modify
   * @param node a node in an operand of a comparison, possibly an assignment or a cast
   * @param anno the annotation to insert for each expression that has the value of {@code node}
   * @param firstNode an operand of the comparison
   * @param secondNode the other operand of the comparison
   */
  protected void insertValueForNodesWithValueOf(
      S store, Node node, AnnotationMirror anno, Node firstNode, Node secondNode) {
    insertValueForNodesWithValueOf(
        store,
        node,
        expr -> analysis.createSingleAnnotationValue(anno, expr.getType()),
        (part, partExpr) -> !mightDenoteOtherValueAfter(part, partExpr, firstNode, secondNode));
  }

  /**
   * Inserts a value into the given store for each node that {@link #nodesWithValueOf} returns for
   * the given node, and for each field that it omits only because a call might write it.
   *
   * @param store the store to modify
   * @param node a node in an operand of a comparison, possibly an assignment or a cast
   * @param valueOf the value to insert for an expression that has the value of {@code node}
   */
  private void insertValueForNodesWithValueOf(
      S store, Node node, Function<JavaExpression, V> valueOf) {
    insertValueForNodesWithValueOf(store, node, valueOf, (part, partExpr) -> true);
  }

  /**
   * Inserts a value into the given store for each node that {@link #nodesWithValueOf} returns for
   * the given node, and for each field that it omits only because a call might write it, if {@code
   * filter} is true of the node and its Java expression.
   *
   * @param store the store to modify
   * @param node a node in an operand of a comparison, possibly an assignment or a cast
   * @param valueOf the value to insert for an expression that has the value of {@code node}
   * @param filter true of each node, and its Java expression, for which to insert a value
   */
  private void insertValueForNodesWithValueOf(
      S store,
      Node node,
      Function<JavaExpression, V> valueOf,
      BiPredicate<Node, JavaExpression> filter) {
    NodesWithValueOfResult split = nodesWithValueOfResult(node);
    for (Node side : split.sides()) {
      JavaExpression expr = JavaExpression.fromNode(side);
      if (filter.test(side, expr)) {
        store.insertValue(expr, valueOf.apply(expr));
      }
    }
    for (Node field : split.fieldsWrittenByCalls()) {
      FieldAccess fieldAccess = (FieldAccess) JavaExpression.fromNode(field);
      if (!filter.test(field, fieldAccess)) {
        continue;
      }
      @Nullable V keptValue =
          store.newFieldValueAfterMethodCall(
              fieldAccess, analysis.atypeFactory, valueOf.apply(fieldAccess));
      if (keptValue != null) {
        store.insertValue(fieldAccess, keptValue);
      }
    }
  }

  /**
   * Returns the result of {@link #nodesWithValueOfResult}, without using the cache, or the result
   * of {@link #nodesWithValueOfWhenAssignmentCompletes} together with the fields that it omits only
   * because a call might write them.
   *
   * @param node a node in an operand of a comparison, or in the right-hand side of {@code
   *     enclosingAssignment} if it is non-null; possibly an assignment or a cast
   * @param enclosingAssignment null to compute the result of {@link #nodesWithValueOfResult}, or
   *     the assignment to pass to {@link #nodesWithValueOfWhenAssignmentCompletes}
   * @return the result of {@link #nodesWithValueOfResult} or of {@link
   *     #nodesWithValueOfWhenAssignmentCompletes} for {@code node}, and the fields that it omits
   *     only because a call might write them
   */
  private NodesWithValueOfResult computeNodesWithValueOf(
      Node node, @Nullable AssignmentNode enclosingAssignment) {
    Node unwrapped = withoutValuePreservingWidening(node);
    List<Node> candidates;
    // True if `node` (or the operand of a value-preserving widening of it) is the only candidate,
    // rather than a side of an assignment or cast.
    boolean nodeIsOnlyCandidate = false;
    if (unwrapped instanceof AssignmentNode
        || (unwrapped instanceof TypeCastNode cast && isValuePreservingCast(cast))) {
      candidates = sidesOfAssignment(unwrapped);
    } else if (unwrapped instanceof WideningConversionNode
        || unwrapped instanceof NarrowingConversionNode) {
      // The loop above looks through value-preserving widening conversions, so this conversion
      // might change the value, as in `i == 16_777_216f` where `i` is converted to `float`.
      // JavaExpression.fromNode ignores the conversion, so no expression has the value of `node`.
      candidates = Collections.emptyList();
    } else {
      // Return the operand of a value-preserving widening conversion, as in `a.length == 1L`, so
      // that a client can recognize it, for example as a field access.
      candidates = Collections.singletonList(unwrapped);
      nodeIsOnlyCandidate = true;
    }
    // Find the written locations only if a candidate might be omitted because of them, because
    // finding them requires the path to the tree of `node`, which can be costly to compute.
    WrittenLocations locationsWrittenUntilComparison = null;
    // The writes that `node` itself performs, if it is the only candidate.
    WrittenLocations ownWrites = new WrittenLocations();
    // The call that is the innermost receiver of `node`, if `node` is a chain of field accesses
    // and array accesses such as `holder().item` or `s.array()[0]`, and the writes that the call
    // itself performs.
    ReceiverCall receiverCall = null;
    WrittenLocations receiverCallWrites = new WrittenLocations();
    List<Node> result = new ArrayList<>(candidates.size());
    List<Node> fieldsWrittenByCalls = new ArrayList<>(0);
    for (Node candidate : candidates) {
      JavaExpression expr = JavaExpression.fromNode(candidate);
      if (isCheckedCandidate(expr)) {
        if (locationsWrittenUntilComparison == null) {
          locationsWrittenUntilComparison =
              locationsWrittenUntilComparison(node, enclosingAssignment);
          // If `node` is the only candidate, its subexpressions might write a location after it
          // is read, as in `i + f()` or `a[f()]` where `f()` writes `i` or `a`. Scanning all the
          // subexpressions also includes writes that precede the reads, which is conservative.
          // A static field access or static method call is an exception: its qualifier, such as
          // `qualify()` in `qualify().f` or `qualify().get()`, is evaluated before the field or
          // method reads anything, and `expr` (`C.f` or `C.get()`) does not contain it, so its
          // writes do not matter. The arguments of a static method call do. Another exception is a
          // chain of field accesses and array accesses that starts with a static field, as in
          // `qualify().holder.item` and `qualify().items[i]`, except that the writes of its
          // indices matter (see `indexTreesOfStaticFieldAccesses`).
          // If `node` is an assignment or a cast, the writes in its operand are accounted for by
          // sidesOfAssignment.
          Tree tree = node.getTree();
          if (nodeIsOnlyCandidate && tree != null) {
            List<ExpressionTree> staticFieldIndexTrees =
                indexTreesOfStaticFieldAccesses(expr, tree);
            MethodInvocationTree staticCall = staticMethodInvocation(expr, tree);
            receiverCall =
                staticFieldIndexTrees == null && staticCall == null
                    ? receiverCallOfAccesses(expr, tree)
                    : null;
            if (staticFieldIndexTrees != null) {
              for (ExpressionTree indexTree : staticFieldIndexTrees) {
                locationsWrittenUntilComparison.scan(indexTree, null);
              }
            } else if (staticCall != null) {
              for (ExpressionTree argument : staticCall.getArguments()) {
                locationsWrittenUntilComparison.scan(argument, null);
              }
            } else if (receiverCall != null) {
              // The field accesses and array accesses perform no writes, but their indices might.
              // The writes of the call itself are checked separately below.
              receiverCall.tree().accept(locationsWrittenUntilComparison, null);
              for (ExpressionTree indexTree : receiverCall.indexTrees()) {
                locationsWrittenUntilComparison.scan(indexTree, null);
              }
              receiverCallWrites.addOwnWrites(receiverCall.tree());
            } else {
              tree.accept(locationsWrittenUntilComparison, null);
            }
            if (staticFieldIndexTrees == null) {
              // Field accesses and array accesses perform no writes themselves.
              ownWrites.addOwnWrites(tree);
            }
          }
        }
        if (locationsWrittenUntilComparison.mayChange(
            withConstantIndex(expr, candidate.getTree()), false)) {
          if (expr instanceof FieldAccess fieldAccess
              && locationsWrittenUntilComparison.mayChangeOnlyByCalls(fieldAccess)) {
            fieldsWrittenByCalls.add(candidate);
          }
          continue;
        }
        // The writes of `node` itself, such as those of the call in `x.g()`, precede the value of
        // this evaluation of `node`.  But a later evaluation of the same expression reads `x`
        // again, and the call might have written `x`.  As for any refinement of the result of a
        // call, the writes do not otherwise matter: a deterministic method returns the same value
        // when it is called again on the same receiver and arguments.
        if (ownWrites.operandMayChange(expr)) {
          continue;
        }
        // Likewise for the writes of the call in `holder().item` or `s.array()[i]` (see
        // `receiverCallOfAccesses`).
        if (receiverCall != null
            && receiverCallWritesMayChangeOperands(receiverCall, receiverCallWrites)) {
          continue;
        }
      }
      result.add(candidate);
    }
    return new NodesWithValueOfResult(
        Collections.unmodifiableList(result), Collections.unmodifiableList(fieldsWrittenByCalls));
  }

  /**
   * Returns the given node, looking through value-preserving widening conversions (see {@link
   * #isValuePreservingConversion}). For example, returns {@code a.length} for the binary numeric
   * promotion of {@code a.length} in {@code a.length == 1L}.
   *
   * @param node a node
   * @return {@code node}, without the value-preserving widening conversions that wrap it
   */
  protected static Node withoutValuePreservingWidening(Node node) {
    while (node instanceof WideningConversionNode widening
        && isValuePreservingConversion(widening)) {
      node = widening.getOperand();
    }
    return node;
  }

  /**
   * Returns true if the given node has its own value when the comparison that contains it
   * completes: that is, if {@link #nodesWithValueOf} returns the node itself, after looking through
   * value-preserving widening conversions. For example, returns true for {@code k} in {@code j + k
   * < a.length}, but false for {@code k} in {@code j + k < (k = a.length)}.
   *
   * @param node a node in an operand of a comparison
   * @return true if {@code node} has its own value when the comparison completes
   */
  protected boolean keepsValueUntilComparisonCompletes(Node node) {
    return nodesWithValueOf(node).contains(withoutValuePreservingWidening(node));
  }

  /**
   * Returns true if {@link #nodesWithValueOf} omits a candidate whose expression is {@code expr}
   * when a write might change the candidate's value: that is, if a store can hold a value for
   * {@code expr} (see {@link CFAbstractStore#canInsertJavaExpression}), or if {@code expr} is a
   * unary or binary operation that does not contain {@link Unknown}.
   *
   * @param expr the expression for a candidate of {@link #nodesWithValueOf}
   * @return true if a candidate whose expression is {@code expr} is omitted when a write might
   *     change its value
   */
  private static boolean isCheckedCandidate(JavaExpression expr) {
    return CFAbstractStore.canInsertJavaExpression(expr)
        || ((expr instanceof UnaryOperation || expr instanceof BinaryOperation)
            && !expr.containsUnknown());
  }

  /**
   * Returns the given expression, with its index replaced by a literal if the expression is an
   * array access whose index is a constant expression that the expression does not represent as a
   * literal, such as {@code (byte) 1} or {@code 0 + 0}. Does the same for the array of an array
   * access and for the receiver of a field access, so that the result for {@code a[0 + 0][i]} is
   * {@code a[0][i]} and the result for {@code a[0 + 0].f} is {@code a[0].f}. Otherwise returns the
   * expression itself. {@link CFAbstractTransfer.WrittenLocations} recognizes distinct elements of
   * the same array only by literal indices, so it uses this method for both the array elements that
   * are written and those that are read.
   *
   * @param expr an expression
   * @param tree the tree for {@code expr}, or null if there is none
   * @return {@code expr}, with each constant index replaced by a literal
   */
  private static JavaExpression withConstantIndex(JavaExpression expr, @Nullable Tree tree) {
    if (expr instanceof FieldAccess fieldAccess
        && !fieldAccess.isStatic()
        && tree instanceof ExpressionTree fieldTree
        && TreeUtils.withoutParens(fieldTree) instanceof MemberSelectTree selectTree) {
      JavaExpression receiver =
          withConstantIndex(fieldAccess.getReceiver(), selectTree.getExpression());
      return receiver.equals(fieldAccess.getReceiver())
          ? expr
          : new FieldAccess(receiver, fieldAccess.getType(), fieldAccess.getField());
    }
    if (!(expr instanceof ArrayAccess arrayAccess)
        || !(tree instanceof ExpressionTree expressionTree)
        || !(TreeUtils.withoutParens(expressionTree) instanceof ArrayAccessTree accessTree)) {
      return expr;
    }
    JavaExpression array = withConstantIndex(arrayAccess.getArray(), accessTree.getExpression());
    boolean changed = !array.equals(arrayAccess.getArray());
    JavaExpression index = arrayAccess.getIndex();
    if (!(index instanceof ValueLiteral)) {
      Type indexType = (Type) TreeUtils.typeOf(accessTree.getIndex());
      Object constant = indexType == null ? null : indexType.constValue();
      if (constant != null) {
        index = new ValueLiteral(indexType, constant);
        changed = true;
      }
    }
    return changed ? new ArrayAccess(arrayAccess.getType(), array, index) : expr;
  }

  /**
   * Returns the given tree if it is an invocation of a static method and {@code expr}, its
   * expression, is a call to that method; otherwise returns null. The qualifier of such an
   * invocation, such as {@code qualify()} in {@code qualify().get()}, is evaluated before the
   * method reads anything, and {@code expr} ({@code C.get()}) does not contain it.
   *
   * @param expr the expression for {@code tree}
   * @param tree a tree
   * @return {@code tree} if it is an invocation of a static method that {@code expr} represents, or
   *     null
   */
  private static @Nullable MethodInvocationTree staticMethodInvocation(
      JavaExpression expr, Tree tree) {
    if (expr instanceof MethodCall mc
        && ElementUtils.isStatic(mc.getElement())
        && tree instanceof MethodInvocationTree methodInvocationTree
        // `expr` might instead be an implicit conversion of `tree`, such as a call to a boxing
        // method.
        && mc.getElement().equals(TreeUtils.elementFromUse(methodInvocationTree))) {
      return methodInvocationTree;
    }
    return null;
  }

  /**
   * A call to a method that is the innermost receiver of a chain of accesses of non-static fields
   * and of array elements, as {@code holder()} is in {@code holder().inner.item}, {@code s.array()}
   * is in {@code s.array()[i]}, and the static {@code Services.holder()} is in {@code
   * Services.holder().item}.
   *
   * @param call the expression for the method call
   * @param tree the tree for the method call
   * @param indices the expressions for the indices of the array accesses in the chain
   * @param indexTrees the trees for the indices of the array accesses in the chain
   */
  private record ReceiverCall(
      MethodCall call,
      MethodInvocationTree tree,
      List<JavaExpression> indices,
      List<ExpressionTree> indexTrees) {}

  /**
   * Returns the call that is the innermost receiver of the given expression, if the expression is a
   * chain of accesses of non-static fields and of array elements whose innermost receiver is a
   * method call, as {@code holder().inner.item}, {@code s.array()[i]}, and {@code
   * Services.holder().item} (for a static method {@code holder}) are. Otherwise returns null.
   *
   * <p>The writes that such a call itself performs precede the reads of the fields and elements, so
   * the values that the reads yield, and that a comparison tests, reflect them. A later evaluation
   * of the chain evaluates the call again, and the store accounts for the writes of that
   * evaluation. So the writes of the call matter only if they might change its receiver or an
   * argument, or an index of an array access in the chain, which a later evaluation reads again: as
   * for any refinement of the result of a call, a deterministic method returns the same value when
   * it is called again on the same receiver and arguments (see {@link
   * #receiverCallWritesMayChangeOperands}). For example, a call {@code holder()} that writes only
   * an unrelated counter does not change the value of {@code holder().item}. The field accesses and
   * array accesses perform no writes, but an index is evaluated after the call and might.
   *
   * <p>The call may be to a static method. Its receiver is then a class name, which no write
   * changes. A caller that scans the whole call also scans its qualifier, such as {@code qualify()}
   * in {@code qualify().holder().item}, which is conservative.
   *
   * @param expr an expression
   * @param tree the tree for {@code expr}
   * @return the call that is the innermost receiver of {@code expr}, or null
   */
  private static @Nullable ReceiverCall receiverCallOfAccesses(JavaExpression expr, Tree tree) {
    boolean isAccess = false;
    List<JavaExpression> indices = new ArrayList<>();
    List<ExpressionTree> indexTrees = new ArrayList<>();
    JavaExpression current = expr;
    Tree currentTree = tree;
    while (currentTree instanceof ExpressionTree currentExpressionTree) {
      ExpressionTree withoutParens = TreeUtils.withoutParens(currentExpressionTree);
      if (current instanceof FieldAccess fa
          && !fa.isStatic()
          && withoutParens instanceof MemberSelectTree select) {
        current = fa.getReceiver();
        currentTree = select.getExpression();
      } else if (current instanceof ArrayAccess aa
          && withoutParens instanceof ArrayAccessTree accessTree) {
        indices.add(aa.getIndex());
        indexTrees.add(accessTree.getIndex());
        current = aa.getArray();
        currentTree = accessTree.getExpression();
      } else {
        break;
      }
      isAccess = true;
    }
    if (isAccess
        && current instanceof MethodCall mc
        && currentTree instanceof ExpressionTree currentExpressionTree
        && TreeUtils.withoutParens(currentExpressionTree) instanceof MethodInvocationTree callTree
        // `current` might instead be an implicit conversion of `callTree`, such as a call to an
        // unboxing method.
        && mc.getElement().equals(TreeUtils.elementFromUse(callTree))) {
      return new ReceiverCall(mc, callTree, indices, indexTrees);
    }
    return null;
  }

  /**
   * Returns true if the given writes, which the call of {@code receiverCall} itself performs, might
   * change a value that a later evaluation of the chain of accesses reads again (see {@link
   * #receiverCallOfAccesses}): the receiver or an argument of the call, or an index of an array
   * access in the chain.
   *
   * @param receiverCall the innermost receiver call of a chain of accesses
   * @param receiverCallWrites the writes that the call of {@code receiverCall} itself performs
   * @return true if {@code receiverCallWrites} might change the receiver or an argument of the
   *     call, or an index of an array access in the chain
   */
  private boolean receiverCallWritesMayChangeOperands(
      ReceiverCall receiverCall, WrittenLocations receiverCallWrites) {
    if (receiverCallWrites.operandMayChange(receiverCall.call())) {
      return true;
    }
    for (JavaExpression index : receiverCall.indices()) {
      if (receiverCallWrites.valueMayChange(index, false)) {
        return true;
      }
    }
    return false;
  }

  /**
   * If the given expression is a static field access, or a chain of accesses of non-static fields
   * and of array elements whose innermost receiver is a static field access, returns the trees for
   * the indices of the array accesses in the chain. Otherwise returns null. For example, for a
   * static field {@code holder}, the result for {@code C.holder.item} is empty and the result for
   * {@code C.holder.items[i]} contains just {@code i}.
   *
   * <p>The qualifier of the static field, such as {@code qualify()} in {@code
   * qualify().holder.item}, is evaluated before any field, array element, or index is read, and the
   * expression does not contain it. So the writes of the qualifier do not matter for the value of
   * the expression. The field accesses and array accesses themselves perform no writes, but an
   * index might.
   *
   * @param expr an expression
   * @param tree the tree for {@code expr}, or null if there is none
   * @return the trees for the indices in {@code expr}, if it is a chain of accesses that starts
   *     with a static field, or null if it is not or if the tree for an index cannot be determined
   */
  private static @Nullable List<ExpressionTree> indexTreesOfStaticFieldAccesses(
      JavaExpression expr, @Nullable Tree tree) {
    List<ExpressionTree> indexTrees = new ArrayList<>();
    JavaExpression current = expr;
    Tree currentTree = tree;
    while (true) {
      // This is null if no tree is known for `current`, which matters only if `current` contains an
      // array access.
      ExpressionTree withoutParens =
          currentTree instanceof ExpressionTree currentExpressionTree
              ? TreeUtils.withoutParens(currentExpressionTree)
              : null;
      if (current instanceof FieldAccess fa) {
        if (fa.isStatic()) {
          return indexTrees;
        }
        current = fa.getReceiver();
        currentTree =
            withoutParens instanceof MemberSelectTree select ? select.getExpression() : null;
      } else if (current instanceof ArrayAccess aa
          && withoutParens instanceof ArrayAccessTree accessTree) {
        indexTrees.add(accessTree.getIndex());
        current = aa.getArray();
        currentTree = accessTree.getExpression();
      } else {
        return null;
      }
    }
  }

  /**
   * Returns true if the given method call unboxes a boxed primitive, as {@code i.intValue()} does
   * for an {@code Integer i}. The CFG inserts such a call for an unboxing conversion, as for the
   * index of {@code a[i]}. Its result depends only on its receiver, because a boxed primitive is
   * immutable. The receiver might also have a type whose values are boxed primitives, such as a
   * type variable {@code T extends Integer} (see {@link TypesUtils#isUnboxable}).
   *
   * @param mc a method call
   * @return true if {@code mc} calls a method such as {@code intValue()} on a boxed primitive
   */
  private boolean isUnboxingCall(MethodCall mc) {
    if (!mc.getArguments().isEmpty()
        || !TypesUtils.isUnboxable(mc.getReceiver().getType(), analysis.getTypes())) {
      return false;
    }
    ExecutableElement method = mc.getElement();
    TypeKind returnKind = method.getReturnType().getKind();
    String unboxingName = returnKind.name().toLowerCase(Locale.ROOT) + "Value";
    return returnKind.isPrimitive() && method.getSimpleName().contentEquals(unboxingName);
  }

  /**
   * Returns true if the result of the given method call depends only on the values of its receiver
   * and arguments, not on any field or array element: that is, if it calls {@code String.length()},
   * {@code String.charAt(int)}, {@code String.indexOf(int)}, {@code
   * java.lang.reflect.Array.getLength(Object)}, an unboxing method (see {@link #isUnboxingCall}),
   * or a deterministic method of {@code Math} or {@code StrictMath}, such as {@code Math.min(int,
   * int)}. A {@code String} and a boxed primitive are immutable, and so is the length of an array.
   * Every parameter of a method of {@code Math} or {@code StrictMath} is a primitive.
   *
   * @param mc a method call
   * @return true if the result of {@code mc} depends only on the values of its receiver and
   *     arguments
   */
  private boolean dependsOnlyOnOperands(MethodCall mc) {
    ExecutableElement method = mc.getElement();
    return method.equals(stringLength)
        || method.equals(stringCharAt)
        || method.equals(stringIndexOfInt)
        || method.equals(arrayGetLength)
        || isUnboxingCall(mc)
        || isDeterministicMathMethod(method);
  }

  /**
   * Returns true if {@code Math} or {@code StrictMath} declares the given method and the method is
   * deterministic. {@code Math.random()} is not deterministic.
   *
   * @param method a method
   * @return true if {@code method} is a deterministic method of {@code Math} or {@code StrictMath}
   */
  private boolean isDeterministicMathMethod(ExecutableElement method) {
    TypeMirror declaringType = method.getEnclosingElement().asType();
    return (TypesUtils.isDeclaredOfName(declaringType, "java.lang.Math")
            || TypesUtils.isDeclaredOfName(declaringType, "java.lang.StrictMath"))
        && (PurityUtils.isDeterministic(analysis.atypeFactory, method)
            || analysis.atypeFactory.isDeterministic(method));
  }

  /**
   * Returns true if the expression for the target of the given assignment might denote, when the
   * assignment completes, a different location than the one that the assignment stores into. Java
   * evaluates the receiver and index of the target before the right-hand side, so that is the case
   * if the right-hand side might write a variable, field, or array element that the receiver or
   * index reads, as {@code h = other} does in {@code h.a = new int[(h = other).n]}: the assignment
   * stores into the old {@code h.a}, but afterward {@code h.a} is {@code other.a}. A caller that
   * relates the right-hand side to the target's expression should not do so then.
   *
   * <p>Also returns true if the target's expression is one that {@link #nodesWithValueOf} does not
   * check, such as one that contains {@link Unknown}.
   *
   * @param assignment an assignment
   * @return true if the expression for the target of {@code assignment} might denote a different
   *     location when {@code assignment} completes than the one that it stores into
   */
  @SuppressWarnings("interning:not.interned") // reference equality of nodes
  protected boolean targetMayDenoteDifferentLocation(AssignmentNode assignment) {
    Node target = assignment.getTarget();
    if (!isCheckedCandidate(JavaExpression.fromNode(target))) {
      return true;
    }
    for (Node side : sidesOfAssignment(assignment)) {
      if (side == target) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns the sides of the given assignment or value-preserving cast that have its value when it
   * completes.
   *
   * <p>The chain that starts with {@code assignment} is {@code assignment}, followed by its operand
   * (the rhs of an assignment, or the operand of a cast) if that is an assignment or a
   * value-preserving cast, followed by that node's operand if that is an assignment or a
   * value-preserving cast, and so on. The chain looks through value-preserving widening
   * conversions. For example, {@code a = b = c} is parsed as {@code a = (b = c)}, and its chain is
   * {@code a = (b = c)} and {@code b = c}. The sides are the targets of the assignments in the
   * chain, such as {@code a} and {@code b}; each value-preserving cast in the chain; and the
   * operand of the last assignment or cast in the chain, such as {@code c}. The result omits each
   * side that a store can hold a value for, or that is a unary or binary operation (see {@link
   * #isCheckedCandidate}), and whose value the rest of the chain might change. For example, the
   * result for {@code s = s + "x"} omits {@code s + "x"}. The result also omits a target that is an
   * element of a fresh array, such as {@code (new int[1])[0]}: that expression denotes an element
   * of a different array at each evaluation.
   *
   * @param assignment an assignment node or a value-preserving cast
   * @return the sides of {@code assignment} that have its value when it completes, in source order
   */
  private List<Node> sidesOfAssignment(Node assignment) {
    // The chain that starts with `assignment`, outermost first.
    List<Node> chain = new ArrayList<>();
    Node rhs = assignment;
    while (true) {
      if (rhs instanceof AssignmentNode a) {
        chain.add(a);
        rhs = a.getExpression();
      } else if (rhs instanceof TypeCastNode cast && isValuePreservingCast(cast)) {
        chain.add(cast);
        rhs = cast.getOperand();
      } else if (rhs instanceof WideningConversionNode widening
          && isValuePreservingConversion(widening)) {
        // JavaExpression.fromNode ignores a widening conversion, so do not add it to the result.
        rhs = widening.getOperand();
      } else {
        break;
      }
    }

    // Java evaluates the receivers and indices of the targets of the assignments in `chain` from
    // left to right, then `rhs` (the operand of the last node in `chain`), and then it stores into
    // the targets from right to left. A cast evaluates nothing but its operand. Visit the sides
    // (`rhs`, and then the nodes of `chain` from last to first) in reverse order of evaluation, so
    // that `written` contains the locations that are written while or after each side is
    // evaluated.
    WrittenLocations written = new WrittenLocations();
    // The assignments in `chain` that might change a value.  A self-assignment, such as
    // `rows[index(0)] = rows[index(0)]`, does not:  it writes back the value that its target
    // already holds.
    List<AssignmentNode> changing = new ArrayList<>(chain.size());
    for (Node n : chain) {
      if (n instanceof AssignmentNode a) {
        Node target = a.getTarget();
        JavaExpression targetExpr = JavaExpression.fromNode(target);
        if (!isSelfAssignment(targetExpr, target, a.getExpression())) {
          changing.add(a);
          written.add(targetExpr, target.getTree());
        }
      }
    }
    Node innermost = chain.get(chain.size() - 1);
    ExpressionTree rhsTree =
        innermost instanceof AssignmentNode a
            ? rhsTree(a)
            : ((TypeCastNode) innermost).getTree().getExpression();
    if (rhsTree != null) {
      rhsTree = TreeUtils.withoutParens(rhsTree);
    }
    // The writes that `rhs` itself performs, such as those of the call in `y = echo(x)`. As in
    // `computeNodesWithValueOf()`, they precede the value of `rhs`, so they matter for `rhs` only
    // if they change an operand of `rhs` (see `WrittenLocations.operandMayChange()`). But they
    // follow the evaluation of the receivers and indices of the targets, so they are added to
    // `written` before the targets are checked.
    WrittenLocations rhsOwnWrites = new WrittenLocations();
    JavaExpression rhsExpr = JavaExpression.fromNode(rhs);
    // Non-null if `rhs` is a chain of field accesses and array accesses that starts with a static
    // field, such as `qualify().f` or `qualify().items[i]`.
    List<ExpressionTree> rhsStaticFieldIndexTrees =
        indexTreesOfStaticFieldAccesses(rhsExpr, rhsTree);
    MethodInvocationTree rhsStaticCall =
        rhsTree == null ? null : staticMethodInvocation(rhsExpr, rhsTree);
    // The call that is the innermost receiver of `rhs`, if `rhs` is a chain of field accesses and
    // array accesses such as `holder().item` (see `receiverCallOfAccesses()`), and the writes that
    // the call itself performs.  As in `computeNodesWithValueOf()`, they precede the reads of the
    // fields and elements, so they matter for `rhs` only if they change an operand of the call or
    // an index.
    ReceiverCall rhsReceiverCall =
        rhsTree == null || rhsStaticCall != null || rhsStaticFieldIndexTrees != null
            ? null
            : receiverCallOfAccesses(rhsExpr, rhsTree);
    WrittenLocations rhsReceiverCallWrites = new WrittenLocations();
    if (rhsTree != null) {
      // Adds the writes of the subexpressions of `rhsTree`, but not its own writes.  If `rhs` is a
      // static field access or static method call, then the writes of its qualifier, such as
      // `qualify()` in `y = qualify().f` or `y = (arg = replacement).get(arg)`, do not matter for
      // `rhs`:  as in `computeNodesWithValueOf()`, the qualifier is evaluated before the arguments
      // and before the field or method reads anything.  Nor do the writes of the call in `y =
      // holder().item`, except as `rhsReceiverCallWrites` checks.  They do matter for the targets,
      // so they are added to `written` below.
      if (rhsStaticCall != null) {
        for (ExpressionTree argument : rhsStaticCall.getArguments()) {
          written.scan(argument, null);
        }
      } else if (rhsReceiverCall != null) {
        rhsReceiverCall.tree().accept(written, null);
        for (ExpressionTree indexTree : rhsReceiverCall.indexTrees()) {
          written.scan(indexTree, null);
        }
        rhsReceiverCallWrites.addOwnWrites(rhsReceiverCall.tree());
      } else if (rhsStaticFieldIndexTrees != null) {
        // The qualifier of the static field is evaluated before the indices.
        for (ExpressionTree indexTree : rhsStaticFieldIndexTrees) {
          written.scan(indexTree, null);
        }
      } else {
        rhsTree.accept(written, null);
      }
      rhsOwnWrites.addOwnWrites(rhsTree);
    }
    // A `+=` string concatenation might call `toString()` after evaluating its rhs and before
    // storing into its target. Only the innermost node of the chain can be a compound assignment,
    // because the expression of a compound assignment node is not an assignment or cast.
    if (innermost instanceof AssignmentNode a
        && a.getTree() instanceof CompoundAssignmentTree compoundAssignmentTree
        && compoundAssignmentTree.getKind() == Tree.Kind.PLUS_ASSIGNMENT) {
      written.addStringConversions(
          compoundAssignmentTree.getVariable(), compoundAssignmentTree.getExpression());
    }
    // The string conversion of a `+=` in `chain` (which calls `toString()`) happens after `rhs` is
    // evaluated and after the receivers and indices of the targets are evaluated.
    for (AssignmentNode a : changing) {
      Tree tree = a.getTree();
      if (tree != null) {
        written.addOwnWrites(tree);
      }
    }
    // The sides that the result contains, in source order: `sides[i]` is the target of
    // `chain.get(i)` if that is an assignment, and `chain.get(i)` itself if that is a cast; and
    // `sides[chain.size()]` is `rhs`. An element is null if the result omits that side.
    Node[] sides = new Node[chain.size() + 1];
    // The number of non-null elements of `sides`, which is the size of the result.
    int resultSize = 0;
    // If the chain stopped at a conversion, then the conversion changes the value (the loop above
    // looks through value-preserving widening conversions). A conversion that can change the
    // value, as from `int` to `float` in `f = i`, yields a node whose expression is that of its
    // operand (`i`) but whose value differs from the operand's, so omit `rhs`.
    // Omitting a narrowing conversion is defensive.  Its operand is a constant, whose value it
    // keeps, or a binary operation such as `b + i` in `b += i`, which reads the target that the
    // chain writes, so mayBeChanged also omits it; the omission keeps this code sound regardless.
    if (!conversionMayChangeValue(rhs)
        && !mayBeChanged(rhs, written)
        && !operandMayBeChanged(rhs, rhsOwnWrites)
        && !(rhsReceiverCall != null
            && receiverCallWritesMayChangeOperands(rhsReceiverCall, rhsReceiverCallWrites))) {
      sides[chain.size()] = rhs;
      resultSize++;
    }
    if (rhsTree != null) {
      // The writes of the qualifier of a static field or static method, and of the receiver call
      // of a chain of accesses, follow the evaluation of the receivers and indices of the targets.
      if (rhsStaticFieldIndexTrees != null || rhsStaticCall != null || rhsReceiverCall != null) {
        written.scan(rhsTree, null);
      } else {
        written.addOwnWrites(rhsTree);
      }
    }
    for (int i = chain.size() - 1; i >= 0; i--) {
      Node side;
      // True if `side` is the target of an assignment that is an element of a fresh array.
      boolean sideIsElementOfFreshArray;
      if (chain.get(i) instanceof AssignmentNode a) {
        side = a.getTarget();
        written.scan(side.getTree(), null);
        // An element of a fresh array, as in `(new int[1])[0] = input`, denotes the initial
        // contents of each array that the creation yields (see `WrittenLocations.valueMayChange`).
        // The assignment writes the element of only the array that this evaluation created, so a
        // later evaluation of the target does not have the assigned value.
        sideIsElementOfFreshArray = isElementOfFreshArray(side);
      } else {
        side = chain.get(i);
        sideIsElementOfFreshArray = false;
      }
      if (!mayBeChanged(side, written) && !sideIsElementOfFreshArray) {
        sides[i] = side;
        resultSize++;
      }
    }

    List<Node> result = new ArrayList<>(resultSize);
    for (Node side : sides) {
      if (side != null) {
        result.add(side);
      }
    }
    return result;
  }

  /**
   * Returns true if the given widening conversion does not change the value of its operand.
   *
   * @param widening a widening conversion
   * @return true if the value of {@code widening} is the value of its operand
   */
  @Pure
  private static boolean isValuePreservingConversion(WideningConversionNode widening) {
    return isValuePreservingConversion(
        widening.getOperand().getType().getKind(), widening.getType().getKind());
  }

  /**
   * Returns true if the given cast does not change the value of its operand: it is a cast between
   * reference types, or a primitive conversion that loses no information.
   *
   * @param cast a cast
   * @return true if the value of {@code cast} is the value of its operand
   */
  @Pure
  protected static boolean isValuePreservingCast(TypeCastNode cast) {
    return isValuePreservingConversion(
        cast.getOperand().getType().getKind(), cast.getType().getKind());
  }

  /**
   * Returns true if a conversion from {@code from} to {@code to} does not change the value that is
   * converted: it is a conversion between reference types, or a primitive conversion that loses no
   * information.
   *
   * @param from the kind of the type that is converted
   * @param to the kind of the type that results from the conversion
   * @return true if the conversion preserves values
   */
  @Pure
  private static boolean isValuePreservingConversion(TypeKind from, TypeKind to) {
    if (!to.isPrimitive() && !from.isPrimitive()) {
      return true;
    }
    if (!to.isPrimitive() || !from.isPrimitive()) {
      // A boxing or unboxing conversion.
      return false;
    }
    return switch (TypeKindUtils.getPrimitiveConversionKind(from, to)) {
      case SAME -> true;
      case NARROWING -> false;
      // byte to char changes negative values, and these widening conversions can lose precision.
      case WIDENING ->
          !(from == TypeKind.BYTE && to == TypeKind.CHAR)
              && !(to == TypeKind.FLOAT && (from == TypeKind.INT || from == TypeKind.LONG))
              && !(to == TypeKind.DOUBLE && from == TypeKind.LONG);
    };
  }

  /**
   * Returns true if the given side of a chain of assignments is a candidate that {@link
   * #nodesWithValueOf} checks (see {@link #isCheckedCandidate}), and writing the given locations
   * might change the side's value.
   *
   * @param side a side of a chain of assignments and casts (see {@link #sidesOfAssignment}): an
   *     entire target, such as {@code a[i]} (not {@code a} or {@code i}), a cast in the chain, or
   *     the entire operand of the last node in the chain
   * @param written the locations that are written while or after {@code side} is evaluated, up to
   *     and including the stores into the targets of the chain. A write to the location that {@code
   *     side} denotes does not change the value of {@code side} when the chain completes: if {@code
   *     side} is a target, the chain later stores its value into that location, and if {@code side}
   *     is the rhs, the write either happens before {@code side} reads the location or stores the
   *     value that {@code side} read.
   * @return true if {@code side} is a checked candidate and writing {@code written} might change
   *     its value
   */
  private boolean mayBeChanged(Node side, WrittenLocations written) {
    JavaExpression expr = JavaExpression.fromNode(side);
    return isCheckedCandidate(expr)
        && written.mayChange(withConstantIndex(expr, side.getTree()), true);
  }

  /**
   * Returns true if the given node is a primitive conversion that might yield a value that differs
   * from the value of its operand: a narrowing conversion, or a widening conversion that is not
   * value-preserving (see {@link #isValuePreservingConversion(WideningConversionNode)}), such as
   * one from {@code int} or {@code long} to {@code float} or from {@code long} to {@code double},
   * which might round (JLS 5.1.2). For example, the {@code int} values 16777216 and 16777217 both
   * convert to the {@code float} value 16777216f.
   *
   * @param node a node
   * @return true if {@code node} is a conversion that might change the value of its operand
   */
  private static boolean conversionMayChangeValue(Node node) {
    if (node instanceof NarrowingConversionNode) {
      return true;
    }
    return node instanceof WideningConversionNode widening
        && !isValuePreservingConversion(widening);
  }

  /**
   * Returns true if the given node is an access of an element of an array that an array creation
   * yields, such as {@code (new int[1])[0]}.
   *
   * @param node a node
   * @return true if {@code node} is an access of an element of a fresh array
   */
  private static boolean isElementOfFreshArray(Node node) {
    return JavaExpression.fromNode(node) instanceof ArrayAccess aa
        && aa.getArray() instanceof ArrayCreation;
  }

  /**
   * Returns true if the given side of a chain of assignments is a candidate that {@link
   * #nodesWithValueOf} checks (see {@link #isCheckedCandidate}), and writing the given locations
   * might change an operand of the side (see {@link WrittenLocations#operandMayChange}).
   *
   * @param side a side of a chain of assignments (see {@link #sidesOfAssignment})
   * @param written the locations that {@code side} itself writes, after its operands are evaluated
   * @return true if {@code side} is a checked candidate and writing {@code written} might change an
   *     operand of it
   */
  private boolean operandMayBeChanged(Node side, WrittenLocations written) {
    JavaExpression expr = JavaExpression.fromNode(side);
    return isCheckedCandidate(expr) && written.operandMayChange(expr);
  }

  /**
   * Returns the tree for the value that the given assignment node assigns: the rhs of an assignment
   * or compound assignment, or the initializer of a variable declaration. Returns null for an
   * increment or decrement.
   *
   * @param assignment an assignment node
   * @return the tree for the value that {@code assignment} assigns, or null if there is none
   */
  private static @Nullable ExpressionTree rhsTree(AssignmentNode assignment) {
    Tree tree = assignment.getTree();
    if (tree instanceof AssignmentTree assignmentTree) {
      return assignmentTree.getExpression();
    } else if (tree instanceof CompoundAssignmentTree compoundAssignmentTree) {
      return compoundAssignmentTree.getExpression();
    } else if (tree instanceof VariableTree variableTree) {
      return variableTree.getInitializer();
    } else {
      return null;
    }
  }

  /**
   * Returns the locations that are written after the given node is evaluated and before the
   * comparison (such as {@code ==} or {@code <}) that contains it completes. They are the locations
   * written by the code in the enclosing expressions that is evaluated after the node, and by those
   * enclosing expressions themselves. For example, if {@code node} is {@code x} in {@code foo(x).f
   * == y}, they are the locations written by the call to {@code foo} and by {@code y}.
   *
   * <p>If no comparison encloses the node, the result contains the locations written up to the
   * outermost enclosing expression, or up to an enclosing lambda or switch expression.
   *
   * <p>If {@code assignment} is non-null, then the result contains the locations that are written
   * after the node is evaluated and before {@code assignment} completes, instead: the writes of the
   * code in the right-hand side of {@code assignment} that is evaluated after the node, and the
   * write of {@code assignment} itself. An enclosing comparison does not matter then. If a lambda
   * or switch expression in the right-hand side encloses the node, then the code after it is not
   * scanned, so the result contains every location.
   *
   * <p>If the node has no source tree, the result contains every non-final field and every array
   * element, but no local variable. If the node's source tree is not in the compilation unit that
   * is being analyzed, the result contains every location.
   *
   * @param node a node
   * @param assignment null, or an assignment whose right-hand side contains {@code node}
   * @return the locations that are written after {@code node} is evaluated and before the
   *     comparison that contains it completes, or before {@code assignment} completes if it is
   *     non-null
   */
  @SuppressWarnings("interning:not.interned") // reference equality of AST nodes
  private WrittenLocations locationsWrittenUntilComparison(
      Node node, @Nullable AssignmentNode assignment) {
    WrittenLocations result = new WrittenLocations();
    // The write of `assignment` itself.  It is added here, rather than when the loop below reaches
    // the tree of `assignment`, because that tree might be a variable declaration, for which
    // `WrittenLocations.addOwnWrites()` adds nothing.
    Tree assignmentTree = null;
    if (assignment != null) {
      result.add(JavaExpression.fromNode(assignment.getTarget()), assignment.getTarget().getTree());
      assignmentTree = assignment.getTree();
    }
    TreePath path = sourcePath(node);
    if (path == null) {
      // `node` has no source tree only if it is a use of a variable that the CFG introduces, such
      // as the variable that holds the value of a switch selector, or a use that the CFG adds, such
      // as the use of a resource variable in the null test that precedes the implicit call to
      // `close()` in a try-with-resources statement.  Source code does not write a variable that
      // the CFG introduces, and the CFG does not write one between a use of it and the completion
      // of the comparison that contains the use.  The CFG adds no code between a use that it adds
      // and the comparison that it adds.  But a comparison in the source code can use a variable
      // that the CFG introduces, as in `switch (x) { ... } == f()`, and `f()` might write any
      // non-final field or array element.
      result.anyHeapLocation = true;
      if (hasNonArtificialTree(node)) {
        // `node` has a source tree, but the tree is not in the compilation unit that is being
        // analyzed.  That happens when a query for a compilation unit that was analyzed earlier
        // replays a block of its CFG (see `CFAbstractAnalysis.nodesWithValueOfCache`).  The code
        // in the comparison is not known, and it might write any local variable.
        result.anyLocalVariable = true;
      }
      return result;
    }
    UnaryTree postfixTree = postfixTreeOfValue(node);
    if (postfixTree != null) {
      // The temporary holds the value of the operand before the increment or decrement, which
      // writes the operand afterward.
      result.addOwnWrites(postfixTree);
    }
    TreePath parentPath = path.getParentPath();
    while (parentPath != null) {
      Tree parent = parentPath.getLeaf();
      if (parent == assignmentTree) {
        // Nothing in `assignment` is evaluated after its right-hand side, which contains `node`.
        // The string conversion of a `+=` happens after it, though.
        result.addOwnWrites(parent);
        return result;
      }
      // The body of a lambda expression is not evaluated with the enclosing expression, and the
      // cases of a switch expression are compared to its selector one at a time.
      if (!(parent instanceof ExpressionTree)
          || parent instanceof LambdaExpressionTree
          || parent instanceof SwitchExpressionTree) {
        break;
      }
      result.scanLaterSubtrees(parent, path.getLeaf());
      if (assignment == null
          && parent instanceof BinaryTree binaryTree
          && TreeUtils.isBinaryComparison(binaryTree)) {
        break;
      }
      result.addOwnWrites(parent);
      path = parentPath;
      parentPath = path.getParentPath();
    }
    if (assignment != null) {
      // The walk stopped before it reached `assignment`, as at a switch expression in its
      // right-hand side, such as in `out = (switch (key) { default -> n; }) + (n = 0)`.  The code
      // in the right-hand side that is evaluated after the stopping point is not known, so it might
      // write any location.
      result.anyHeapLocation = true;
      result.anyLocalVariable = true;
    }
    return result;
  }

  /**
   * Returns true if the code that is evaluated after {@code node} and before the comparison that
   * contains it completes might change the value of {@code node}. For example, returns true for the
   * left operand of {@code i > (i = 0)}, and for the left operand of {@code f == clearF()} if
   * {@code f} is a non-final field. Unlike {@link #nodesWithValueOf}, this method also considers
   * expressions that no store can hold a value for, such as {@code i - 1}.
   *
   * <p>A client that refines one operand of a comparison with a fact that mentions the other
   * operand can use this method to check that the fact holds after the comparison. To check the
   * expressions that an annotation of {@code node} contains, rather than {@code node} itself, use
   * {@link #containsExpressionChangedBeforeComparisonCompletes}.
   *
   * <p>If {@code node} is an assignment, cast, or conversion, its value is the value of its operand
   * (see {@link #valueSource}), so this method checks whether the operand might change after it is
   * evaluated, including by the writes of the assignment. For example, returns false for {@code
   * (limit = a.length)} in {@code (limit = a.length) > i}, but true if the right operand writes
   * {@code a}.
   *
   * @param node an operand of a comparison
   * @return true if the code that is evaluated after {@code node} and before the comparison
   *     completes might change the value of {@code node}
   */
  protected boolean mayBeChangedByLaterOperand(Node node) {
    Node source = valueSource(node);
    WrittenLocations written = locationsWrittenUntilComparison(source, null);
    // If nothing is written, then not even an expression that is not represented precisely, such
    // as the conditional expression in `i < (flag ? x : y)`, can change.
    return !written.isEmpty() && written.mayChange(JavaExpression.fromNode(source), false);
  }

  /**
   * Returns true if the given annotation contains a Java expression whose value might change after
   * the given node is evaluated and before the comparison (such as {@code ==} or {@code <}) that
   * contains the node completes. The Java expressions in an annotation are the strings that {@link
   * DependentTypesHelper} parses, such as {@code "a"} in {@code @LTLengthOf("a")}.
   *
   * <p>An annotation of {@code node} describes the values that the expressions in the annotation
   * had when {@code node} was evaluated. A client that uses the annotation to refine a different
   * node according to the outcome of the comparison can call this method to discard an annotation
   * that might no longer hold when the comparison completes. For example, in {@code x > (i = (b =
   * c).length)}, the type {@code @IndexFor("b")} of {@code x} is about the array that {@code b}
   * referred to before the right operand reassigned {@code b}, so it does not imply that {@code i}
   * is an index for {@code b} afterward. To check {@code node} itself, use {@link
   * #mayBeChangedByLaterOperand}.
   *
   * <p>If {@code node} is an assignment, cast, or conversion, its annotation describes the value of
   * its operand, so this method considers the writes after that operand is evaluated, including the
   * writes by the assignment. For example, in {@code (bound = x) > limit}, the type
   * {@code @LessThan("bound")} of {@code x} does not hold after {@code bound = x}.
   *
   * @param anno an annotation of {@code node}
   * @param node a node in an operand of a comparison
   * @return true if {@code anno} contains a Java expression whose value might change after {@code
   *     node} is evaluated and before the comparison completes
   */
  protected boolean containsExpressionChangedBeforeComparisonCompletes(
      AnnotationMirror anno, Node node) {
    return containsExpressionChangedBeforeComparisonCompletes(Collections.singleton(anno), node);
  }

  /**
   * Returns true if any of the given annotations contains a Java expression whose value might
   * change after the given node is evaluated and before the comparison that contains the node
   * completes. This is like {@link #containsExpressionChangedBeforeComparisonCompletes(
   * AnnotationMirror, Node)}, but it computes the locations that might be written only once for all
   * the annotations.
   *
   * @param annos annotations of {@code node}
   * @param node a node in an operand of a comparison
   * @return true if any of {@code annos} contains a Java expression whose value might change after
   *     {@code node} is evaluated and before the comparison completes
   */
  protected boolean containsExpressionChangedBeforeComparisonCompletes(
      Collection<? extends AnnotationMirror> annos, Node node) {
    if (annos.isEmpty()) {
      return false;
    }
    Predicate<AnnotationMirror> changed = annotationChangedBeforeComparisonCompletes(node);
    if (changed == null) {
      return false;
    }
    for (AnnotationMirror anno : annos) {
      if (changed.test(anno)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns a test for whether an annotation of the given node contains a Java expression whose
   * value might change after the node is evaluated and before the comparison that contains the node
   * completes. Returns null if no annotation of {@code node} contains such an expression, as when
   * no variable, field, or array element is written in that time.
   *
   * <p>The test is equivalent to {@link #containsExpressionChangedBeforeComparisonCompletes(
   * AnnotationMirror, Node)}, but it computes the locations that might be written only once. A
   * client that tests many annotations of the same node, such as one annotation for each expression
   * in a type, can call this method once and apply the result to each annotation.
   *
   * <p>The test returns true for an annotation that contains an expression that cannot be parsed,
   * or a string that represents such an error (see {@link DependentTypesError}): such an expression
   * is not known to be unchanged.
   *
   * @param node a node in an operand of a comparison
   * @return a test for whether an annotation of {@code node} contains a Java expression whose value
   *     might change after {@code node} is evaluated and before the comparison completes, or null
   *     if no annotation of {@code node} contains such an expression
   */
  protected @Nullable Predicate<AnnotationMirror> annotationChangedBeforeComparisonCompletes(
      Node node) {
    DependentTypesHelper dependentTypesHelper = analysis.atypeFactory.getDependentTypesHelper();
    if (!dependentTypesHelper.hasDependentAnnotations()) {
      return null;
    }
    Predicate<JavaExpression> mayChange = mayChangeBeforeComparisonCompletes(node);
    if (mayChange == null) {
      return null;
    }
    TreePath path = sourcePath(valueSource(node));
    if (path == null) {
      // The expressions in an annotation cannot be parsed without a path, so treat each annotation
      // that contains an expression as changed.
      return anno -> {
        if (containsExpressionError(anno)) {
          return true;
        }
        boolean[] result = {false};
        dependentTypesHelper.convertAnnotationMirror(
            expression -> {
              result[0] = true;
              return null;
            },
            anno);
        return result[0];
      };
    }
    return anno -> {
      // An expression that is an error string, or that cannot be parsed, is not known to be
      // unchanged.  `convertAnnotationMirror` does not pass an error string to the function below,
      // and it catches a parse exception that the function throws.
      if (containsExpressionError(anno)) {
        return true;
      }
      boolean[] result = {false};
      dependentTypesHelper.convertAnnotationMirror(
          expression -> {
            JavaExpression expr;
            try {
              expr = analysis.atypeFactory.parseJavaExpressionString(expression, path);
            } catch (JavaExpressionParseException e) {
              result[0] = true;
              throw e;
            }
            if (mayChange.test(expr)) {
              result[0] = true;
            }
            return expr;
          },
          anno);
      return result[0];
    };
  }

  /**
   * Returns true if a Java expression element of the given annotation contains a string that
   * represents an error in a Java expression (see {@link DependentTypesError#isExpressionError}).
   * {@link DependentTypesHelper#convertAnnotationMirror} passes such a string through without
   * parsing it. A string in an element that is not a Java expression, such as that of a qualifier
   * that has no Java expression elements, is not considered.
   *
   * @param anno an annotation
   * @return true if a Java expression element of {@code anno} contains an expression error string
   */
  private boolean containsExpressionError(AnnotationMirror anno) {
    return analysis.atypeFactory.getDependentTypesHelper().hasExpressionError(anno);
  }

  /**
   * Returns a test for Java expressions whose values might change after the given node is evaluated
   * and before the comparison that contains the node completes. Returns null if no variable, field,
   * or array element is written in that time.
   *
   * <p>This is like {@link #containsExpressionChangedBeforeComparisonCompletes}, but it lets a
   * client test each expression in an annotation separately, so that the client can discard only
   * the parts of the annotation that might no longer hold. For example, in {@code limit == (i =
   * keep(k, a = new int[0]))}, the bound for {@code b} in the type {@code @LTLengthOf({"a", "b"})}
   * of {@code limit} still holds after the comparison, but the bound for {@code a} does not.
   *
   * <p>If {@code node} is an assignment, cast, or conversion, this method considers the writes
   * after its operand is evaluated, including the writes by the assignment, as {@link
   * #containsExpressionChangedBeforeComparisonCompletes} does.
   *
   * @param node a node in an operand of a comparison
   * @return a test for whether the value of an expression might change after {@code node} is
   *     evaluated and before the comparison completes, or null if no location is written in that
   *     time
   */
  protected @Nullable Predicate<JavaExpression> mayChangeBeforeComparisonCompletes(Node node) {
    WrittenLocations written = locationsWrittenUntilComparison(valueSource(node), null);
    if (written.isEmpty()) {
      return null;
    }
    return expr -> written.mayChange(expr, false);
  }

  /**
   * Returns a test for Java expressions whose values might change after the given node is evaluated
   * and before the given assignment completes, including by the write of the assignment itself.
   * Returns null if no variable, field, or array element is written in that time. This is like
   * {@link #mayChangeBeforeComparisonCompletes}, but for a node in the right-hand side of an
   * assignment rather than in an operand of a comparison (see {@link
   * #nodesWithValueOfWhenAssignmentCompletes}). For example, in {@code d = keep(n, a = new
   * int[0])}, the type of {@code n} might mention the array that {@code a} referred to before the
   * call, and the test for {@code n} holds for {@code a}.
   *
   * @param node a node in the right-hand side of {@code assignment}
   * @param assignment an assignment
   * @return a test for whether the value of an expression might change after {@code node} is
   *     evaluated and before {@code assignment} completes, or null if no location is written in
   *     that time
   */
  protected @Nullable Predicate<JavaExpression> mayChangeBeforeAssignmentCompletes(
      Node node, AssignmentNode assignment) {
    WrittenLocations written = locationsWrittenUntilComparison(valueSource(node), assignment);
    if (written.isEmpty()) {
      return null;
    }
    return expr -> written.mayChange(expr, false);
  }

  /**
   * Returns the node whose value the given node has, looking through assignments, casts, and
   * conversions. For example, returns {@code x} for {@code (int) (bound = x)}.
   *
   * @param node a node
   * @return the innermost operand of the chain of assignments, casts, and conversions that starts
   *     with {@code node}
   */
  private static Node valueSource(Node node) {
    while (true) {
      if (node instanceof AssignmentNode assignment) {
        node = assignment.getExpression();
      } else if (node instanceof TypeCastNode cast) {
        node = cast.getOperand();
      } else if (node instanceof WideningConversionNode widening) {
        node = widening.getOperand();
      } else if (node instanceof NarrowingConversionNode narrowing) {
        node = narrowing.getOperand();
      } else {
        return node;
      }
    }
  }

  /**
   * Returns the path to the tree of the given node. If the node has no tree, or if its tree is not
   * in the compilation unit (as for the artificial tree of an unboxing conversion), returns the
   * path to the postfix increment or decrement if the node is the temporary variable that holds its
   * value (see {@link #postfixTreeOfTemporary}), and otherwise the result of this method for the
   * first operand of the node for which that result is non-null.
   *
   * @param node a node
   * @return the path to the source tree that {@code node} represents, or null if there is none
   */
  protected @Nullable TreePath sourcePath(Node node) {
    Tree tree = node.getTree();
    if (tree != null) {
      TreePath path = analysis.atypeFactory.getPath(tree);
      if (path != null) {
        return path;
      }
    }
    UnaryTree postfixTree = postfixTreeOfTemporary(node);
    if (postfixTree != null) {
      return analysis.atypeFactory.getPath(postfixTree);
    }
    for (Node operand : node.getOperands()) {
      TreePath path = sourcePath(operand);
      if (path != null) {
        return path;
      }
    }
    return null;
  }

  /**
   * Returns true if the given node, or an operand of it (recursively), has a tree that the CFG did
   * not create. {@link #sourcePath} returns null for such a node only if that tree is not in the
   * compilation unit that is being analyzed.
   *
   * @param node a node
   * @return true if {@code node} or an operand of it has a tree that is not artificial
   */
  private boolean hasNonArtificialTree(Node node) {
    Tree tree = node.getTree();
    if (tree != null && analysis.atypeFactory.getEnclosingElementForArtificialTree(tree) == null) {
      return true;
    }
    for (Node operand : node.getOperands()) {
      if (hasNonArtificialTree(operand)) {
        return true;
      }
    }
    return false;
  }

  /**
   * If the given node has the value of a postfix increment or decrement such as {@code i++},
   * returns the postfix tree. Otherwise, returns null. The node has that value if it is the
   * temporary variable that holds the value (see {@link #postfixTreeOfTemporary}), or if it is an
   * unboxing conversion that the CFG inserts for that variable, as in {@code i++ >= j} where {@code
   * i} is an {@code Integer} and {@code j} is an {@code int}: the CFG unboxes the temporary by
   * calling {@code intValue()} on it.
   *
   * @param node a node
   * @return the postfix increment or decrement whose value {@code node} has, or null
   */
  private @Nullable UnaryTree postfixTreeOfValue(Node node) {
    if (node instanceof MethodInvocationNode unboxing
        && !node.getInSource()
        && unboxing.getArguments().isEmpty()
        && node.getType().getKind().isPrimitive()) {
      Node receiver = unboxing.getTarget().getReceiver();
      if (TypesUtils.isUnboxable(receiver.getType(), analysis.getTypes())) {
        return postfixTreeOfTemporary(receiver);
      }
    }
    return postfixTreeOfTemporary(node);
  }

  /**
   * If the given node is the artificial temporary variable that the CFG uses for the value of a
   * postfix increment or decrement such as {@code i++}, returns the postfix tree. Otherwise,
   * returns null.
   *
   * <p>The CFG translates {@code i++} to an assignment {@code tempPostfix = i}, whose tree is the
   * postfix tree, followed by the increment of {@code i} and then by a use of {@code tempPostfix},
   * which is the value of the postfix expression. The increment might be in a different basic block
   * than the use, as when unboxing {@code i} might throw an exception. So this method searches
   * {@code node}'s block, and then its predecessors through blocks that have a single predecessor,
   * for the assignment to the temporary variable. The CFG gives each temporary variable a unique
   * name, and it assigns the variable only once, before every use; so an assignment to the variable
   * in {@code node}'s block precedes {@code node}.
   *
   * @param node a node
   * @return the postfix increment or decrement whose value {@code node} holds, or null
   */
  private @Nullable UnaryTree postfixTreeOfTemporary(Node node) {
    if (!(node instanceof LocalVariableNode local) || node.getInSource()) {
      return null;
    }
    Block block = node.getBlock();
    if (block == null) {
      return null;
    }
    String name = local.getName();
    // Guards against a cycle of blocks that each have a single predecessor, in unreachable code.
    Set<Block> visited = new HashSet<>();
    while (visited.add(block)) {
      Map<String, @Nullable UnaryTree> assignments =
          analysis.localVariableAssignmentsCache.computeIfAbsent(
              block, CFAbstractTransfer::localVariableAssignments);
      if (assignments.containsKey(name)) {
        return assignments.get(name);
      }
      Set<Block> predecessors = block.getPredecessors();
      if (predecessors.size() != 1) {
        return null;
      }
      block = predecessors.iterator().next();
    }
    return null;
  }

  /**
   * Returns the local variables that the given block assigns. The result maps the name of each such
   * variable to the postfix increment or decrement that is the tree of its last assignment in the
   * block, or to null if that tree is not a postfix increment or decrement.
   *
   * @param block a block
   * @return a map from the name of each local variable that {@code block} assigns to the postfix
   *     tree of its last assignment in {@code block}, or to null
   */
  private static Map<String, @Nullable UnaryTree> localVariableAssignments(Block block) {
    Map<String, @Nullable UnaryTree> result = new HashMap<>();
    for (Node blockNode : block.getNodes()) {
      if (blockNode instanceof AssignmentNode assignment
          && assignment.getTarget() instanceof LocalVariableNode target) {
        UnaryTree postfixTree =
            assignment.getTree() instanceof UnaryTree unaryTree
                    && (unaryTree.getKind() == Tree.Kind.POSTFIX_INCREMENT
                        || unaryTree.getKind() == Tree.Kind.POSTFIX_DECREMENT)
                ? unaryTree
                : null;
        result.put(target.getName(), postfixTree);
      }
    }
    return result;
  }

  /**
   * Returns the direct subtrees of the given tree, in the order in which a {@link TreeScanner}
   * visits them. For an expression, that is the order in which Java evaluates them; for example,
   * the receiver and then the arguments of a method call.
   *
   * @param tree a tree
   * @return the direct subtrees of {@code tree}
   */
  private static List<Tree> directSubtrees(Tree tree) {
    List<Tree> result = new ArrayList<>();
    tree.accept(
        new TreeScanner<Void, Void>() {
          @Override
          public Void scan(@Nullable Tree subtree, Void p) {
            if (subtree != null) {
              result.add(subtree);
            }
            return null;
          }
        },
        null);
    return result;
  }

  /**
   * The locations that the evaluation of some code might write. A location is a local variable, a
   * field, or an array element, such as {@code x}, {@code o.f}, or {@code a[i]}. {@link #add} adds
   * a write to a given location, and {@link #scan} adds the writes that evaluating a tree might
   * perform: its assignments, compound assignments, increments, decrements, method calls, object
   * creations, string conversions, record patterns, enhanced {@code for} loops over an {@code
   * Iterable}, and try-with-resources statements. A method call, object creation, string conversion
   * (which calls {@code toString()}), record pattern (which calls record component accessors),
   * enhanced {@code for} loop over an {@code Iterable} (which calls {@code iterator()}), or
   * try-with-resources statement (which calls {@code close()}) might write every non-final field
   * and every array element, unless the method or constructor is side-effect-free; {@link
   * #anyHeapLocation} records that. A call to a method that has a {@code @SideEffectsOnly}
   * annotation writes only what the annotation lists and what is reached through it, as {@link
   * CFAbstractStore} judges; {@link #sideEffectsOnlyWrites} records that.
   *
   * <p>{@link #scan} does not descend into lambda bodies or class bodies, because they do not
   * execute when the tree is evaluated. The writes of such a body to fields and array elements are
   * accounted for by the method call or object creation that executes the body, and such a body
   * cannot assign a local variable that is declared outside the body. {@link #scan} does not
   * descend into annotations either: javac represents an annotation argument as an assignment, as
   * in {@code @IntVal(value = {0, 1})}, but it does not assign a variable.
   *
   * <p>{@link #mayChange} uses the analysis's rules for aliasing and purity (see {@link
   * CFAbstractAnalysis#canAlias} and {@link AnnotatedTypeFactory#isSideEffectFree}). Like the
   * store, which keeps refinements across a call to a side-effect-free method, this class does not
   * account for the writes of a static initializer that a method call, object creation, or static
   * field access might run by initializing a class.
   */
  private final class WrittenLocations extends TreeScanner<Void, Void> {

    /** The local variables that might be written. */
    private final List<LocalVariable> locals = new ArrayList<>();

    /** The fields that might be written. */
    private final List<FieldAccess> fields = new ArrayList<>();

    /** The array elements that might be written. */
    private final List<ArrayAccess> arrayElements = new ArrayList<>();

    /**
     * True if every non-final field and every array element might be written, as by a call to a
     * method that is not side-effect-free.
     */
    private boolean anyHeapLocation = false;

    /**
     * True if a call to a method or constructor that is not side-effect-free might write every
     * non-final field and every array element.
     */
    private boolean anyHeapLocationByCall = false;

    /**
     * True if an assignment, compound assignment, increment, or decrement might write every
     * non-final field and every array element.
     */
    private boolean anyHeapLocationByAssignment = false;

    /**
     * True if every local variable might be written, as when the code that is evaluated is not
     * known.
     */
    private boolean anyLocalVariable = false;

    /**
     * The expressions that a call to a method with a {@code @SideEffectsOnly} annotation might
     * side-effect, viewpoint-adapted to the call (see {@link
     * CFAbstractAnalysis#getSideEffectsOnlyExpressions}). Such a call writes only these expressions
     * and what is reached through them, as {@link CFAbstractStore} judges when it updates a store
     * for the call.
     */
    private final List<JavaExpression> sideEffectsOnlyWrites = new ArrayList<>();

    /**
     * If non-null, every value that is written to an element in {@link #arrayElements} has this
     * type. Null if the types of the written values are not known.
     */
    private final @Nullable TypeMirror arrayElementValueType;

    /** Creates an empty set of locations. */
    WrittenLocations() {
      this(null);
    }

    /**
     * Creates an empty set of locations.
     *
     * @param arrayElementValueType if non-null, the type of every value that is written to an array
     *     element that is added to this set. Then this set does not include an element of an array
     *     that cannot hold a non-null value of the type.
     */
    WrittenLocations(@Nullable TypeMirror arrayElementValueType) {
      this.arrayElementValueType = arrayElementValueType;
    }

    /**
     * Returns true if no location might be written.
     *
     * @return true if no location might be written
     */
    boolean isEmpty() {
      return locals.isEmpty()
          && fields.isEmpty()
          && arrayElements.isEmpty()
          && !anyHeapLocation
          && !anyLocalVariable
          && sideEffectsOnlyWrites.isEmpty();
    }

    /**
     * Returns true if these writes might modify the object that {@code operand} denotes, as a call
     * to a method that is not side-effect-free might. Such a write might change the abstract value
     * of the object, if side effects unrefine aliases (see {@link
     * GenericAnnotatedTypeFactory#sideEffectsUnrefineAliases}).
     *
     * <p>A write to a field or an array element modifies the object that holds it: the receiver of
     * an instance field (but no object, for a static field), or the array. So does a call to a
     * method with a {@code @SideEffectsOnly} annotation that writes such a location (see {@link
     * #sideEffectsOnlyMayModify}).
     *
     * @param operand an expression whose value is an object
     * @return true if these writes might modify the object that {@code operand} denotes
     */
    boolean mayModifyObject(JavaExpression operand) {
      if (anyHeapLocation) {
        return true;
      }
      for (FieldAccess field : fields) {
        if (holderMayBe(field, operand)) {
          return true;
        }
      }
      for (ArrayAccess arrayElement : arrayElements) {
        if (holderMayBe(arrayElement, operand)) {
          return true;
        }
      }
      for (JavaExpression seOnlyExpr : sideEffectsOnlyWrites) {
        if (sideEffectsOnlyMayModify(seOnlyExpr, operand)) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns true if a call that side-effects {@code seOnlyExpr} (an expression that a
     * {@code @SideEffectsOnly} annotation lists, viewpoint-adapted to the call) might modify the
     * object that {@code operand} denotes. Such a call might modify the object that {@code
     * seOnlyExpr} denotes, and every object reached through it, whether {@code seOnlyExpr}
     * designates an object or a location (see {@link
     * CFAbstractAnalysis#designatesSideEffectedObject}), so this method returns true if {@code
     * seOnlyExpr} might be a mutable object (see {@link #mayBeMutable}).
     *
     * <p>This method returns false if {@code seOnlyExpr} is the null literal (as when the
     * annotation lists a formal parameter and the call passes {@code null}), which denotes no
     * object, or if {@code seOnlyExpr} designates an object of primitive type or of an immutable
     * type such as {@code Integer} or {@code String}, which the call cannot modify. If {@code
     * seOnlyExpr} designates a location of such a type, the call might reassign the location, which
     * modifies only the object that holds it (see {@link #holderMayBe}): no object for a static
     * field, the receiver for an instance field, and the array for an array element. The values of
     * a type variable such as {@code T extends Integer} are boxed primitives, which are immutable
     * (see {@link TypesUtils#isUnboxable}). If {@code seOnlyExpr} is a class literal, the call
     * might write the static fields of the class and every object reached through them, so this
     * method returns true if {@code operand} might be a mutable object.
     *
     * <p>This method also returns false if {@code seOnlyExpr} is a fresh array that can hold no
     * existing object (see {@link #reachesNoExistingObject}), as {@code new Object[0]} is. The call
     * creates the array after {@code operand} was evaluated, so the array is not the object that
     * {@code operand} denotes, and it reaches no object that existed before the call.
     *
     * @param seOnlyExpr an expression that a call might side-effect
     * @param operand an expression whose value is an object
     * @return true if a call that side-effects {@code seOnlyExpr} might modify the object that
     *     {@code operand} denotes
     */
    private boolean sideEffectsOnlyMayModify(JavaExpression seOnlyExpr, JavaExpression operand) {
      TypeMirror seOnlyType = seOnlyExpr.getType();
      if (seOnlyType.getKind() == TypeKind.NULL) {
        return false;
      } else if (seOnlyExpr instanceof ClassName) {
        // An explicit class literal in the annotation, such as `@SideEffectsOnly("State.class")`,
        // permits writes to the static fields of `State` and to every object reached through
        // them, which might be the object that `operand` denotes.  A class literal that is passed
        // as an argument for a formal parameter that the annotation lists is not among the
        // side-effected expressions (see `CFAbstractAnalysis.getSideEffectsOnlyExpressions`).
        return mayBeMutable(operand.getType());
      } else if (seOnlyExpr instanceof ArrayCreation arrayCreation
          && reachesNoExistingObject(arrayCreation)) {
        // The call creates the fresh array after `operand` was evaluated, so the array is not the
        // object that `operand` denotes, and it reaches no object that existed before the call.
        return false;
      } else if (mayBeMutable(seOnlyType)
          && !TypesUtils.isUnboxable(seOnlyType, analysis.getTypes())) {
        return true;
      } else if (analysis.designatesSideEffectedObject(seOnlyExpr)) {
        // The call cannot modify an immutable object, and it does not reassign the location, if
        // any, that holds the object.
        return false;
      } else {
        return holderMayBe(seOnlyExpr, operand);
      }
    }

    /**
     * Returns true if the object that holds the given location might be the object that {@code
     * operand} denotes, or might be reached from it: the receiver of an instance field, or the
     * array of an array element. A static field has no such object.
     *
     * <p>The abstract value of an object might depend on the state of an object that it reaches, so
     * a write to a location of such an object might change it. For example, the size of a list
     * {@code a} might depend on {@code a.state.marker}, so a write to {@code a.state.marker}
     * modifies the list, even if no object is both of the type of {@code a.state} and of the type
     * of {@code a}. This method recognizes an object that is reached from {@code operand} only if
     * the holder's expression accesses it through an object that might be {@code operand}, as
     * {@code a.state} and {@code p.state} do if {@code p} might be {@code a}.
     *
     * <p>This method is unsound for a holder that is reached from {@code operand} but that the
     * holder's expression does not access through such an object, such as a local variable {@code
     * c} after {@code c = a.state}: it returns false for a write to {@code c.marker} when no object
     * is both of the type of {@code c} and of the type of {@code a}. As for {@link
     * CFAbstractStore#sideEffectsOnlyMayChangeValue}, accounting for such a holder by types alone
     * would treat nearly every write to a field as modifying every operand. TODO: account for the
     * objects that are reached from {@code operand}.
     *
     * @param location a field access or an array access
     * @param operand an expression whose value is an object
     * @return true if writing {@code location} might modify the object that {@code operand} denotes
     */
    private boolean holderMayBe(JavaExpression location, JavaExpression operand) {
      JavaExpression holder;
      if (location instanceof FieldAccess fa) {
        if (fa.isStatic()) {
          return false;
        }
        holder = fa.getReceiver();
      } else if (location instanceof ArrayAccess aa) {
        holder = aa.getArray();
      } else {
        throw new BugInCF("Not a field access or array access: " + location);
      }
      while (true) {
        if (mayBeSameObject(holder, operand)) {
          return true;
        }
        if (holder instanceof FieldAccess holderField && !holderField.isStatic()) {
          holder = holderField.getReceiver();
        } else if (holder instanceof ArrayAccess holderElement) {
          holder = holderElement.getArray();
        } else {
          return false;
        }
      }
    }

    /**
     * Returns true if the two expressions might denote the same object. This is more conservative
     * than {@link CFAbstractAnalysis#canAlias}, which judges by erased types and so returns false
     * for two unrelated types even if one object can have both because one of them is an interface
     * (see {@link TypesUtils#canAlias}). For example, an {@code Integer} is both a {@code Number}
     * and a {@code Comparable}, and an {@code Integer[]} is both a {@code Number[]} and a {@code
     * Comparable[]}. This method returns true for such types (see {@link #mayHaveCommonSubtype}).
     *
     * @param a an expression
     * @param b another expression
     * @return true if {@code a} and {@code b} might denote the same object
     */
    private boolean mayBeSameObject(JavaExpression a, JavaExpression b) {
      return analysis.canAlias(a, b) || mayHaveCommonSubtype(a.getType(), b.getType());
    }

    /**
     * Returns true if the two types are class or interface types, or arrays with the same number of
     * dimensions of such types, and some class might be a subtype of both because at least one of
     * them is an interface: either both are interfaces, or one is an interface and the other is a
     * class that is not final. A type variable or an intersection type is treated as each of its
     * erased bounds, as in {@link TypesUtils#canAlias}: for example, a {@code T[]} where {@code T
     * extends Comparable<T>} and a {@code Number[]} might both be an {@code Integer[]}. A union
     * type is treated as each of its alternatives, as in {@link TypesUtils#canAlias}. Returns false
     * for any other types, for which {@link CFAbstractAnalysis#canAlias} decides.
     *
     * @param a a type
     * @param b another type
     * @return true if a class might implement interface {@code a} or {@code b} and be a subtype of
     *     the other
     */
    private boolean mayHaveCommonSubtype(TypeMirror a, TypeMirror b) {
      // A value of a union type, such as the type of `e` in `catch (E1 | E2 e)`, has the type of
      // at least one alternative, as in `TypesUtils.canAlias`.
      if (a.getKind() == TypeKind.UNION) {
        for (TypeMirror alternative : ((UnionType) a).getAlternatives()) {
          if (mayHaveCommonSubtype(alternative, b)) {
            return true;
          }
        }
        return false;
      }
      if (b.getKind() == TypeKind.UNION) {
        return mayHaveCommonSubtype(b, a);
      }
      TypeMirror typeA = a;
      TypeMirror typeB = b;
      while (typeA.getKind() == TypeKind.ARRAY && typeB.getKind() == TypeKind.ARRAY) {
        typeA = ((ArrayType) typeA).getComponentType();
        typeB = ((ArrayType) typeB).getComponentType();
      }
      if (isTypeVariableOrIntersection(typeA) || isTypeVariableOrIntersection(typeB)) {
        for (TypeMirror boundA : declaredBounds(typeA)) {
          for (TypeMirror boundB : declaredBounds(typeB)) {
            if (mayHaveCommonSubtype(boundA, boundB)) {
              return true;
            }
          }
        }
        return false;
      }
      if (typeA.getKind() != TypeKind.DECLARED || typeB.getKind() != TypeKind.DECLARED) {
        return false;
      }
      TypeElement elementA = (TypeElement) ((DeclaredType) typeA).asElement();
      TypeElement elementB = (TypeElement) ((DeclaredType) typeB).asElement();
      boolean aIsInterface = elementA.getKind().isInterface();
      boolean bIsInterface = elementB.getKind().isInterface();
      if (aIsInterface && bIsInterface) {
        return true;
      } else if (aIsInterface) {
        return !elementB.getModifiers().contains(Modifier.FINAL);
      } else if (bIsInterface) {
        return !elementA.getModifiers().contains(Modifier.FINAL);
      } else {
        return false;
      }
    }

    /**
     * Returns true if the given type is a type variable or an intersection type.
     *
     * @param type a type
     * @return true if {@code type} is a type variable or an intersection type
     */
    private boolean isTypeVariableOrIntersection(TypeMirror type) {
      return type.getKind() == TypeKind.TYPEVAR || type.getKind() == TypeKind.INTERSECTION;
    }

    /**
     * Returns the erased bounds of the given type: the erased upper bounds of a type variable, each
     * erased bound of an intersection type, or the type itself for any other type.
     *
     * @param type a type
     * @return the erased bounds of {@code type}
     */
    private List<TypeMirror> declaredBounds(TypeMirror type) {
      if (type.getKind() == TypeKind.TYPEVAR) {
        return declaredBounds(((TypeVariable) type).getUpperBound());
      } else if (type.getKind() == TypeKind.INTERSECTION) {
        List<TypeMirror> result = new ArrayList<>();
        for (TypeMirror bound : ((IntersectionType) type).getBounds()) {
          result.addAll(declaredBounds(bound));
        }
        return result;
      } else {
        return Collections.singletonList(analysis.getTypes().erasure(type));
      }
    }

    /**
     * Adds a write to the location that the given tree denotes.
     *
     * @param targetTree the target of an assignment, compound assignment, increment, or decrement
     */
    void add(ExpressionTree targetTree) {
      add(JavaExpression.fromTree(targetTree), targetTree);
    }

    /**
     * Adds a write to the given location.
     *
     * @param target a location that is written
     * @param targetTree the tree for {@code target}, or null if there is none. If {@code target} is
     *     an array access whose index is a constant expression that {@code target} does not
     *     represent as a literal, such as {@code (byte) 1}, this method records a write to the
     *     element at the index's constant value, as {@link #constantIndex} requires (see {@link
     *     #withConstantIndex}).
     */
    void add(JavaExpression target, @Nullable Tree targetTree) {
      target = withConstantIndex(target, targetTree);
      if (target instanceof LocalVariable localVariable) {
        locals.add(localVariable);
      } else if (target instanceof FieldAccess fieldAccess) {
        fields.add(fieldAccess);
      } else if (target instanceof ArrayAccess arrayAccess) {
        arrayElements.add(arrayAccess);
      } else {
        // `target` is not represented precisely, as when it is an `Unknown`. A local variable is
        // always represented as a `LocalVariable`, so `target` is a field or an array element, and
        // a write to every field and array element includes it.
        anyHeapLocation = true;
        anyHeapLocationByAssignment = true;
      }
    }

    /**
     * Adds the writes that the given tree performs itself, after its subtrees are evaluated: the
     * write of an assignment, compound assignment, increment, or decrement, and the writes of a
     * method call, object creation, string conversion, record pattern, enhanced {@code for} loop
     * over an {@code Iterable}, or try-with-resources statement. Does not add the writes of the
     * subtrees. Does not add the write of a self-assignment such as {@code m = m}, which does not
     * change the value of its target.
     *
     * @param tree a tree
     */
    void addOwnWrites(Tree tree) {
      if (tree instanceof AssignmentTree assignmentTree) {
        if (!analysis.getTypeFactory().getDependentTypesHelper().isSelfAssignment(assignmentTree)) {
          add(assignmentTree.getVariable());
        }
      } else if (tree instanceof CompoundAssignmentTree compoundAssignmentTree) {
        add(compoundAssignmentTree.getVariable());
        if (tree.getKind() == Tree.Kind.PLUS_ASSIGNMENT) {
          addStringConversions(
              compoundAssignmentTree.getVariable(), compoundAssignmentTree.getExpression());
        }
      } else if (tree instanceof UnaryTree unaryTree) {
        switch (tree.getKind()) {
          case PREFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_INCREMENT, POSTFIX_DECREMENT ->
              add(unaryTree.getExpression());
          default -> {}
        }
      } else if (tree instanceof MethodInvocationTree methodInvocationTree) {
        addMethodInvocation(methodInvocationTree);
      } else if (tree instanceof NewClassTree newClassTree) {
        // For an anonymous class, this is the constructor of the anonymous class, which executes
        // its initializers.
        addCall(TreeUtils.elementFromUse(newClassTree));
      } else if (tree instanceof BinaryTree binaryTree && tree.getKind() == Tree.Kind.PLUS) {
        addStringConversions(binaryTree.getLeftOperand(), binaryTree.getRightOperand());
      } else if (TreeUtils.isDeconstructionPatternTree(tree)) {
        addRecordAccessorCalls(tree);
      } else if (tree instanceof EnhancedForLoopTree enhancedForLoopTree
          && TreeUtils.typeOf(enhancedForLoopTree.getExpression()).getKind() != TypeKind.ARRAY) {
        // A loop over an `Iterable` calls `iterator()`, `hasNext()`, and `next()`, whose
        // implementations are not known statically.  A loop over an array calls no method.
        addUnknownCall();
      } else if (tree instanceof TryTree tryTree) {
        // A try-with-resources statement implicitly calls `close()` on each resource.
        for (Tree resource : tryTree.getResources()) {
          addResourceClose(resource);
        }
      }
    }

    /**
     * Adds the writes of the call to {@code close()} that a try-with-resources statement implicitly
     * performs on the given resource. The method is resolved as the control flow graph resolves it
     * (see {@link org.checkerframework.javacutil.trees.TreeBuilder#buildCloseMethodAccess}). If it
     * cannot be resolved, every field and array element might be written. A variable declaration
     * whose initializer is the null literal adds nothing, because Java does not close a null
     * resource.
     *
     * @param resource a resource of a try-with-resources statement: a variable declaration or an
     *     expression
     */
    private void addResourceClose(Tree resource) {
      if (resource instanceof VariableTree variableTree) {
        ExpressionTree initializer = variableTree.getInitializer();
        if (initializer != null
            && TreeUtils.withoutParens(initializer).getKind() == Tree.Kind.NULL_LITERAL) {
          // A resource that is initialized to null is not closed.  Its initializer and the body
          // are scanned separately.
          return;
        }
      }
      TypeMirror resourceType = TreeUtils.typeOf(resource);
      ExecutableElement close =
          resourceType == null
              ? null
              : ElementUtils.resolveNoArgumentCall(resourceType, "close", analysis.getEnv());
      if (close == null) {
        addUnknownCall();
      } else {
        JavaExpression receiver =
            resource instanceof VariableTree variableTree
                ? JavaExpression.fromVariableTree(variableTree)
                : JavaExpression.fromTree((ExpressionTree) resource);
        addNoArgumentCall(close, receiver);
      }
    }

    /**
     * Adds the writes of the calls to record component accessors that matching the given record
     * pattern performs, such as the call to {@code x()} when matching {@code R(var x)}. The writes
     * of nested record patterns are added when they are scanned.
     *
     * <p>This method does not determine the receiver of the calls, which is the value that is
     * matched. So if an accessor has a {@code @SideEffectsOnly} annotation that mentions {@code
     * this}, this method treats the call as writing every field and array element.
     *
     * @param deconstructionPattern a record pattern (a {@code DeconstructionPatternTree})
     */
    private void addRecordAccessorCalls(Tree deconstructionPattern) {
      TypeElement record = TypesUtils.getTypeElement(TreeUtils.typeOf(deconstructionPattern));
      if (record == null || record.getKind() != ElementKind.RECORD) {
        addUnknownCall();
        return;
      }
      JavaExpression receiver = new Unknown(deconstructionPattern);
      for (RecordComponentElement component : record.getRecordComponents()) {
        ExecutableElement accessor = component.getAccessor();
        if (accessor == null) {
          addUnknownCall();
        } else {
          addNoArgumentCall(accessor, receiver);
        }
      }
    }

    /**
     * Adds the writes of a call to a method that is not known statically: every non-final field and
     * every array element, unless every method is assumed to be side-effect-free, as with {@code
     * -AassumeSideEffectFree}.
     */
    private void addUnknownCall() {
      if (!assumeSideEffectFree) {
        anyHeapLocation = true;
        anyHeapLocationByCall = true;
      }
    }

    /**
     * Adds the writes of a call to the given method or constructor. Ignores a
     * {@code @SideEffectsOnly} annotation on it.
     *
     * @param method a method or constructor that is called
     */
    private void addCall(ExecutableElement method) {
      if (!analysis.getTypeFactory().isSideEffectFree(method)) {
        anyHeapLocation = true;
        anyHeapLocationByCall = true;
      }
    }

    /**
     * Adds the writes of an implicit call {@code receiver.method()}, such as a call to {@code
     * close()} or to a record component accessor. As for {@link #addMethodInvocation}, if {@code
     * method} has a {@code @SideEffectsOnly} annotation, the call writes only what the annotation
     * lists and what is reached through it.
     *
     * @param method a method that has no formal parameters
     * @param receiver the receiver of the call; an {@link Unknown} if it is not known
     */
    private void addNoArgumentCall(ExecutableElement method, JavaExpression receiver) {
      if (!analysis.getTypeFactory().isSideEffectFree(method)) {
        addSideEffectsOnlyWrites(analysis.getSideEffectsOnlyExpressions(method, receiver));
      }
    }

    /**
     * Adds the writes of the given method invocation. If the invoked method has a {@code
     * SideEffectsOnly} annotation, the invocation writes only the expressions that the annotation
     * lists, viewpoint-adapted to the invocation, and what is reached through them. Otherwise, it
     * writes every field and array element, unless the method is side-effect-free.
     *
     * @param tree a method invocation
     */
    private void addMethodInvocation(MethodInvocationTree tree) {
      if (analysis.getTypeFactory().isSideEffectFree(TreeUtils.elementFromUse(tree))) {
        return;
      }
      addSideEffectsOnlyWrites(sideEffectsOnlyExpressions(tree));
    }

    /**
     * Adds the writes of a call that side-effects only the given expressions and what is reached
     * through them.
     *
     * @param seOnlyExprs the expressions that the call side-effects, viewpoint-adapted to the call;
     *     or null if they are not known, in which case the call might write every field and array
     *     element
     */
    private void addSideEffectsOnlyWrites(@Nullable List<JavaExpression> seOnlyExprs) {
      if (seOnlyExprs == null) {
        anyHeapLocation = true;
        anyHeapLocationByCall = true;
      } else {
        for (JavaExpression seOnlyExpr : seOnlyExprs) {
          // The null literal, as when the annotation lists a formal parameter and the call passes
          // `null`, denotes no object, so a side effect on it writes nothing.
          if (seOnlyExpr.getType().getKind() != TypeKind.NULL) {
            sideEffectsOnlyWrites.add(seOnlyExpr);
          }
        }
      }
    }

    /**
     * Returns the expressions that the given method invocation side-effects, as listed by the
     * {@code @SideEffectsOnly} annotation of the invoked method and viewpoint-adapted to the
     * invocation (see {@link CFAbstractAnalysis#getSideEffectsOnlyExpressions}). Returns null if
     * the method has no such annotation, if an expression cannot be represented at the invocation,
     * or if the invocation has no node in the control flow graph that is being analyzed or in the
     * results of the type factory.
     *
     * @param tree a method invocation
     * @return the expressions that {@code tree} side-effects, or null if they are not known
     */
    private @Nullable List<JavaExpression> sideEffectsOnlyExpressions(MethodInvocationTree tree) {
      Set<Node> nodes = analysis.getNodesForTree(tree);
      if (nodes == null) {
        // A query for a control flow graph that was analyzed earlier replays a block of that graph
        // (see `CFAbstractAnalysis.nodesWithValueOfCache`), but `analysis` still holds the graph
        // that it analyzed last.  The results of the type factory contain the earlier graph.
        nodes = analysis.getTypeFactory().getNodesForTree(tree);
        if (nodes == null) {
          return null;
        }
      }
      // A tree can correspond to more than one node, as when a finally block is duplicated.
      List<JavaExpression> result = null;
      for (Node node : nodes) {
        MethodInvocationNode methodInvocationNode = invocationNodeOf(node, tree);
        if (methodInvocationNode != null) {
          List<JavaExpression> seOnlyExprs =
              analysis.getSideEffectsOnlyExpressions(methodInvocationNode);
          if (seOnlyExprs == null) {
            return null;
          }
          if (result == null) {
            result = new ArrayList<>(seOnlyExprs);
          } else {
            result.addAll(seOnlyExprs);
          }
        }
      }
      return result;
    }

    /**
     * Returns the node for the given method invocation, given a node that the control flow graph
     * maps the invocation to. That node is the invocation itself, unless the invocation's value is
     * implicitly converted: then it is the conversion, such as a widening conversion or a call to a
     * boxing or unboxing method such as {@code Integer.valueOf}, and the invocation is an operand
     * of it (recursively).
     *
     * @param node a node that the control flow graph maps {@code tree} to
     * @param tree a method invocation
     * @return the node for {@code tree}, or null if it is not {@code node} or found by looking
     *     through conversions in {@code node}
     */
    @SuppressWarnings("interning:not.interned") // reference equality of AST nodes
    private @Nullable MethodInvocationNode invocationNodeOf(Node node, MethodInvocationTree tree) {
      if (node instanceof MethodInvocationNode methodInvocationNode
          && methodInvocationNode.getTree() == tree) {
        return methodInvocationNode;
      }
      List<Node> operands;
      if (node instanceof WideningConversionNode
          || node instanceof NarrowingConversionNode
          || node instanceof StringConversionNode) {
        operands = new ArrayList<>(node.getOperands());
      } else if (node instanceof MethodInvocationNode conversion && !node.getInSource()) {
        // A boxing conversion passes the value as an argument, and an unboxing conversion calls a
        // method on it.
        operands = new ArrayList<>(conversion.getArguments());
        operands.add(conversion.getTarget().getReceiver());
      } else {
        return null;
      }
      for (Node operand : operands) {
        MethodInvocationNode result = invocationNodeOf(operand, tree);
        if (result != null) {
          return result;
        }
      }
      return null;
    }

    /**
     * Adds the writes of the string conversions of the given operands of a {@code +} or {@code +=}
     * operator, if it is a string concatenation. A string conversion of a reference that is not a
     * {@code String} calls its {@code toString()} method.
     *
     * @param left the left operand of a {@code +} or {@code +=} operator
     * @param right the right operand of the operator
     */
    private void addStringConversions(ExpressionTree left, ExpressionTree right) {
      TypeMirror leftType = TreeUtils.typeOf(left);
      TypeMirror rightType = TreeUtils.typeOf(right);
      if ((TypesUtils.isString(leftType) || TypesUtils.isString(rightType))
          && (callsToString(leftType) || callsToString(rightType))) {
        // Every override of `toString()` has the purity annotations of `Object.toString()`.
        addCall(objectToString);
      }
    }

    /**
     * Returns true if a string conversion of a value of the given type calls {@code toString()}.
     * That is not so for a primitive, for null, or for a {@code String}. Every value of a type
     * whose upper bound is {@code String}, such as a type variable {@code T extends String}, is a
     * {@code String}, because {@code String} is final.
     *
     * @param type the type of an operand of a string concatenation
     * @return true if a string conversion of a value of {@code type} calls {@code toString()}
     */
    private boolean callsToString(TypeMirror type) {
      return !type.getKind().isPrimitive()
          && type.getKind() != TypeKind.NULL
          && !TypesUtils.isString(type)
          && !analysis.getTypes().isSubtype(type, stringType);
    }

    /**
     * Adds the writes of the direct subtrees of {@code parent} that are evaluated after {@code
     * child}.
     *
     * @param parent an expression
     * @param child a direct subtree of {@code parent}
     */
    @SuppressWarnings("interning:not.interned") // reference equality of AST nodes
    void scanLaterSubtrees(Tree parent, Tree child) {
      if (parent instanceof BinaryTree binaryTree && skipsRightOperand(binaryTree)) {
        // `child` is the left operand, and the right operand is not evaluated.
        return;
      }
      if (parent instanceof ConditionalExpressionTree conditional) {
        if (conditional.getCondition() == child) {
          scanArms(conditional);
        }
        // Otherwise, `child` is an arm, and the other arm is not evaluated.
        return;
      }
      boolean afterChild = false;
      for (Tree subtree : directSubtrees(parent)) {
        if (afterChild) {
          scan(subtree, null);
        } else if (subtree == child) {
          afterChild = true;
        }
      }
    }

    @Override
    public Void scan(@Nullable Tree tree, Void p) {
      if (tree != null) {
        addOwnWrites(tree);
      }
      return super.scan(tree, p);
    }

    @Override
    public Void visitBinary(BinaryTree tree, Void p) {
      if (skipsRightOperand(tree)) {
        scan(tree.getLeftOperand(), p);
        return null;
      }
      return super.visitBinary(tree, p);
    }

    @Override
    public Void visitConditionalExpression(ConditionalExpressionTree tree, Void p) {
      scan(tree.getCondition(), p);
      scanArms(tree);
      return null;
    }

    /**
     * Adds the writes of the arms of the given conditional expression that might be evaluated: the
     * arm that the condition selects if the condition is a constant, and otherwise both arms.
     *
     * @param tree a conditional expression
     */
    private void scanArms(ConditionalExpressionTree tree) {
      Boolean condition = constantBooleanValue(tree.getCondition());
      if (condition == null || condition) {
        scan(tree.getTrueExpression(), null);
      }
      if (condition == null || !condition) {
        scan(tree.getFalseExpression(), null);
      }
    }

    /**
     * Returns true if the given tree is a conditional-and ({@code &&}) whose left operand is the
     * constant {@code false}, or a conditional-or ({@code ||}) whose left operand is the constant
     * {@code true}. Java never evaluates the right operand of such a tree, so it performs no
     * writes.
     *
     * @param tree a binary tree
     * @return true if Java never evaluates the right operand of {@code tree}
     */
    private boolean skipsRightOperand(BinaryTree tree) {
      Tree.Kind kind = tree.getKind();
      if (kind != Tree.Kind.CONDITIONAL_AND && kind != Tree.Kind.CONDITIONAL_OR) {
        return false;
      }
      Boolean left = constantBooleanValue(tree.getLeftOperand());
      return left != null && (kind == Tree.Kind.CONDITIONAL_AND ? !left : left);
    }

    /**
     * Returns the value of the given boolean expression if it is a constant expression, or null
     * otherwise.
     *
     * @param tree a boolean expression
     * @return the value of {@code tree} if it is a constant, or null
     */
    private @Nullable Boolean constantBooleanValue(ExpressionTree tree) {
      Type type = (Type) TreeUtils.typeOf(tree);
      // javac represents a boolean constant as an Integer: 0 for false and 1 for true.
      if (type != null && type.constValue() instanceof Integer value) {
        return value != 0;
      }
      return null;
    }

    @Override
    public Void visitAnnotation(AnnotationTree tree, Void p) {
      return null;
    }

    @Override
    public Void visitLambdaExpression(LambdaExpressionTree tree, Void p) {
      return null;
    }

    @Override
    public Void visitClass(ClassTree tree, Void p) {
      return null;
    }

    /**
     * Returns true if writing these locations might change the value of {@code expr}: that is, if
     * evaluating {@code expr} after the writes might yield a different value than evaluating it
     * before them.
     *
     * <p>A write to a local variable changes only expressions that contain the variable. A write to
     * a field changes only accesses of the same field, and method calls. A write to an array
     * element changes only accesses of arrays that might alias the written array (except at a
     * different constant index), and method calls. A call to a method such as {@code
     * String.length()} or {@code Integer.intValue()} whose result depends only on its receiver and
     * arguments (see {@link #dependsOnlyOnOperands}) changes only if its receiver or an argument
     * changes. An array creation always changes, because each evaluation creates a different array,
     * but the length of a fresh array changes only if its first dimension changes (see {@link
     * #freshArrayLengthMayChange}), and an element of a fresh array changes only if a dimension, an
     * initializer, or the index changes (see {@link #freshArrayContentsMayChange}), unless the
     * element is a subarray that the creation allocates. A string concatenation with an operand
     * whose string conversion calls {@code toString()} on a possibly mutable object, as in {@code
     * "p" + box}, changes like a method call. Each evaluation of a string concatenation that is not
     * a constant expression creates a different string, so a use that might depend on the string's
     * identity, such as {@code id("p" + i)}, always changes, but {@code "p" + i} itself and {@code
     * ("p" + i).length()} change only if {@code i} does (see {@link #contentsMayChange}). A change
     * to the abstract value of a receiver, index, argument, or operand does not matter (see {@link
     * #valueMayChange}). If side effects unrefine aliases (see {@link
     * GenericAnnotatedTypeFactory#sideEffectsUnrefineAliases}), then a write to any field or array
     * element also changes {@code expr} itself (but not its subexpressions, such as a receiver or
     * index) if other code can modify its abstract value (see {@link
     * JavaExpression#isModifiableByOtherCode}).
     *
     * @param expr an expression
     * @param ignoreOwnLocation true if a write to the location that {@code expr} denotes (if it is
     *     a variable, field access, or array access) does not matter, but a write that changes
     *     which location {@code expr} denotes (that is, a write to its receiver or index) does
     *     matter
     * @return true if evaluating {@code expr} after writing these locations might yield a different
     *     value than evaluating it before
     */
    boolean mayChange(JavaExpression expr, boolean ignoreOwnLocation) {
      if (!ignoreOwnLocation
          && analysis.atypeFactory.sideEffectsUnrefineAliases
          && expr.isModifiableByOtherCode()
          && (anyHeapLocation
              || CFAbstractStore.sideEffectsOnlyMayChangeValue(
                  analysis, expr, sideEffectsOnlyWrites))) {
        // As in CFAbstractStore#updateForMethodCall, a write might change the abstract value of
        // the object that `expr` denotes, even if `expr` still denotes the same object.  If
        // `ignoreOwnLocation` is true, the value of `expr` is stored into its location after these
        // writes, so its abstract value is the one that was stored.
        return true;
      }
      return contentsMayChange(expr, ignoreOwnLocation);
    }

    /**
     * Returns true if writing these locations might change the value of an operand of {@code expr}:
     * the receiver or an argument of a method call, or an operand of a unary or binary operation.
     * Unlike {@link #mayChange}, ignores whether the writes might change the value of {@code expr}
     * itself even though its operands do not change, as they might for a method call.
     *
     * @param expr an expression
     * @return true if writing these locations might change the value of an operand of {@code expr}
     */
    boolean operandMayChange(JavaExpression expr) {
      if (expr instanceof MethodCall mc) {
        return receiverOrArgumentMayChange(mc);
      } else if (expr instanceof UnaryOperation uo) {
        return valueMayChange(uo.getOperand(), false);
      } else if (expr instanceof BinaryOperation bo) {
        return binaryOperandMayChange(bo);
      } else {
        return false;
      }
    }

    /**
     * Returns true if writing these locations might change the receiver or an argument of the given
     * method call. If the method's result depends only on the contents of its receiver and
     * arguments (see {@link #dependsOnlyOnOperands}), ignores which string a string concatenation
     * creates.
     *
     * @param mc a method call
     * @return true if writing these locations might change the receiver or an argument of {@code
     *     mc}
     */
    private boolean receiverOrArgumentMayChange(MethodCall mc) {
      boolean contentsOnly = dependsOnlyOnOperands(mc);
      JavaExpression receiver = mc.getReceiver();
      if (contentsOnly ? contentsMayChange(receiver, false) : valueMayChange(receiver, false)) {
        return true;
      }
      for (JavaExpression arg : mc.getArguments()) {
        if (contentsOnly ? contentsMayChange(arg, false) : valueMayChange(arg, false)) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns true if writing these locations might change an operand of the given binary
     * operation. If the operation is a string concatenation, ignores which string is created by an
     * operand that is itself a string concatenation, because only the characters of that string
     * matter.
     *
     * @param bo a binary operation
     * @return true if writing these locations might change an operand of {@code bo}
     */
    private boolean binaryOperandMayChange(BinaryOperation bo) {
      return isStringConcatenation(bo)
          ? contentsMayChange(bo.getLeft(), false) || contentsMayChange(bo.getRight(), false)
          : valueMayChange(bo.getLeft(), false) || valueMayChange(bo.getRight(), false);
    }

    /**
     * Returns true if the given binary operation is a string concatenation.
     *
     * @param bo a binary operation
     * @return true if {@code bo} is a string concatenation
     */
    private static boolean isStringConcatenation(BinaryOperation bo) {
      return bo.getOperationKind() == Tree.Kind.PLUS && TypesUtils.isString(bo.getType());
    }

    /**
     * Returns true if {@code expr} is a compile-time constant expression, such as {@code PREFIX +
     * "x"} where {@code PREFIX} is a static final field that is initialized to a string literal.
     * Examines the operands of {@code expr}, because the type of an expression that was parsed from
     * a string, such as an element of an annotation, does not indicate that it is a constant.
     *
     * @param expr an expression
     * @return true if {@code expr} is a compile-time constant expression
     */
    private static boolean isConstantExpression(JavaExpression expr) {
      if (expr.getType() instanceof Type type && type.constValue() != null) {
        return true;
      } else if (expr instanceof ValueLiteral) {
        // The null literal is not a constant expression.
        return expr.getType().getKind() != TypeKind.NULL;
      } else if (expr instanceof LocalVariable localVariable) {
        return localVariable.getElement().getConstantValue() != null;
      } else if (expr instanceof FieldAccess fa) {
        // An access of an instance field through a receiver, such as `this.f`, is not a constant
        // expression.
        return fa.isStatic() && fa.getField().getConstantValue() != null;
      } else if (expr instanceof UnaryOperation uo) {
        return isConstantExpression(uo.getOperand());
      } else if (expr instanceof BinaryOperation bo) {
        return isConstantExpression(bo.getLeft()) && isConstantExpression(bo.getRight());
      } else {
        return false;
      }
    }

    /**
     * Returns true if writing these locations might change the value of {@code expr}, as for {@link
     * #valueMayChange}, except that if {@code expr} is a string concatenation, this method
     * considers only the characters of the string, not which string the concatenation creates. For
     * example, {@code ("x" + i).length()} depends only on the characters of {@code "x" + i}.
     *
     * @param expr an expression
     * @param ignoreOwnLocation true if a write to the location that {@code expr} denotes does not
     *     matter; see {@link #mayChange}
     * @return true if evaluating {@code expr} after writing these locations might yield a different
     *     value (for a string concatenation, different characters) than evaluating it before
     */
    boolean contentsMayChange(JavaExpression expr, boolean ignoreOwnLocation) {
      if (!(expr instanceof BinaryOperation bo && isStringConcatenation(bo))) {
        return valueMayChange(expr, ignoreOwnLocation);
      }
      if ((toStringMayReadHeap(bo.getLeft().getType())
              || toStringMayReadHeap(bo.getRight().getType()))
          && mayWriteHeap()) {
        // The string conversion of an operand calls its `toString()` method, whose result might
        // depend on any field or array element, as for a method call.
        return true;
      }
      return binaryOperandMayChange(bo);
    }

    /**
     * Returns true if writing these locations might change the value of {@code expr}, not counting
     * a change to the abstract value of the object that {@code expr} denotes. This is like {@link
     * #mayChange}, but it ignores {@link GenericAnnotatedTypeFactory#sideEffectsUnrefineAliases},
     * and it considers which string a string concatenation creates (see {@link
     * #contentsMayChange}). For example, if {@code expr} is {@code a}, a write to {@code a} changes
     * it, but a write to {@code a.f} or {@code a[0]} does not.
     *
     * <p>This method checks the subexpressions of {@code expr}, such as a receiver or index. A
     * write that changes only the abstract value of the object that a subexpression denotes does
     * not change which object the subexpression denotes, so it does not change the value of {@code
     * expr}. For example, a heap write does not change which location {@code h.list} denotes, even
     * if the object that {@code h} denotes is mutable.
     *
     * @param expr an expression
     * @param ignoreOwnLocation true if a write to the location that {@code expr} denotes does not
     *     matter (see {@link #mayChange})
     * @return true if evaluating {@code expr} after writing these locations might yield a different
     *     value than evaluating it before
     */
    boolean valueMayChange(JavaExpression expr, boolean ignoreOwnLocation) {
      if (expr instanceof LocalVariable) {
        return !ignoreOwnLocation && (anyLocalVariable || locals.contains(expr));
      } else if (expr instanceof FieldAccess fa) {
        if (fa.getReceiver() instanceof ArrayCreation ac
            && fa.getField().getSimpleName().contentEquals("length")) {
          return freshArrayLengthMayChange(ac);
        }
        return (!ignoreOwnLocation && mayWriteField(fa)) || valueMayChange(fa.getReceiver(), false);
      } else if (expr instanceof ArrayAccess aa) {
        if (aa.getArray() instanceof ArrayCreation ac) {
          // No code but the creation itself can write an element of a fresh array, so the element
          // is determined by the creation's dimensions and initializers and by the index.  An
          // initializer that is itself an array creation changes (see the `ArrayCreation` case
          // below).
          if (ac.getDimensions().size() >= 2 && ac.getDimensions().get(1) != null) {
            // A creation with a second dimension, such as `new int[1][1]`, creates a fresh
            // subarray as each element on each evaluation.  A creation without one, such as `new
            // int[1][]`, creates no subarray:  each element is null.
            return true;
          }
          Long index = constantIndex(aa.getIndex());
          List<JavaExpression> initializers = ac.getInitializers();
          if (index != null && index >= 0 && index < initializers.size()) {
            // The element is the value of the selected initializer.  The writes that evaluating
            // the other initializers performs are among these locations, so they are accounted for
            // if they affect the selected initializer.
            return valueMayChange(initializers.get(index.intValue()), false);
          }
          return freshArrayContentsMayChange(ac) || valueMayChange(aa.getIndex(), false);
        }
        return (!ignoreOwnLocation && mayWriteArrayElement(aa))
            || valueMayChange(aa.getArray(), false)
            || valueMayChange(aa.getIndex(), false);
      } else if (expr instanceof MethodCall mc) {
        if (mc.getElement().equals(arrayGetLength)
            && mc.getArguments().get(0) instanceof ArrayCreation ac) {
          return freshArrayLengthMayChange(ac);
        }
        if (!dependsOnlyOnOperands(mc) && mayWriteHeap()) {
          return true;
        }
        return receiverOrArgumentMayChange(mc);
      } else if (expr instanceof ArrayCreation) {
        // Each evaluation creates a fresh array, which is a different object than the array that
        // any other evaluation creates, even though `ArrayCreation.equals` compares array creations
        // structurally.  A method such as `System.identityHashCode` can distinguish the two arrays.
        // The cases above handle uses that depend only on the contents of a fresh array.
        return true;
      } else if (expr instanceof UnaryOperation uo) {
        return valueMayChange(uo.getOperand(), false);
      } else if (expr instanceof BinaryOperation bo) {
        if (isStringConcatenation(bo)) {
          // Each evaluation of a string concatenation creates a fresh string, as for an array
          // creation, unless the concatenation is a constant expression, whose value is interned.
          // `contentsMayChange` handles uses that depend only on the characters of the string.
          return !isConstantExpression(bo);
        }
        return binaryOperandMayChange(bo);
      } else {
        // An Unknown, such as a conditional expression, might be changed, unless nothing is
        // written.
        return !isEmpty()
            && !(expr instanceof ClassName
                || expr instanceof FormalParameter
                || expr instanceof SuperReference
                || expr instanceof ThisReference
                || expr instanceof ValueLiteral);
      }
    }

    /**
     * Returns true if writing these locations might change the value of the given field access only
     * because a call might write the field that it denotes: a call that is not side-effect-free, or
     * a call to a method whose {@code @SideEffectsOnly} annotation permits it to write the field.
     * The store keeps part of a refinement of such a field across such a call (see {@link
     * CFAbstractStore#newFieldValueAfterMethodCall}). Returns false if an assignment might write
     * the field or change its receiver, or if side effects unrefine aliases (see {@link
     * GenericAnnotatedTypeFactory#sideEffectsUnrefineAliases}), because then the store keeps no
     * refinement of the field across the call.
     *
     * @param fa a field access
     * @return true if writing these locations might change the value of {@code fa} only because a
     *     call might write the field that it denotes
     */
    boolean mayChangeOnlyByCalls(FieldAccess fa) {
      if (anyHeapLocationByAssignment
          || fa.isFinal()
          || analysis.atypeFactory.sideEffectsUnrefineAliases) {
        return false;
      }
      if (!anyHeapLocationByCall && !sideEffectsOnlyMayIncludeField(fa)) {
        // No call might write the field.
        return false;
      }
      return !explicitFieldsMayInclude(fa) && !mayChange(fa.getReceiver(), false);
    }

    /**
     * Returns true if writing these locations might change the length of the array that the given
     * array creation yields. Unlike {@link #valueMayChange}, this method does not consider which
     * array the creation yields, which differs at each evaluation.
     *
     * @param ac an array creation
     * @return true if writing these locations might change the length of the array that {@code ac}
     *     yields
     */
    private boolean freshArrayLengthMayChange(ArrayCreation ac) {
      // The length of a fresh array is its first dimension, or the number of its initializers if it
      // has no dimension.  It does not depend on which array the creation yields, nor on the values
      // of the initializers.
      JavaExpression dimension = ac.getDimensions().isEmpty() ? null : ac.getDimensions().get(0);
      return dimension != null && valueMayChange(dimension, false);
    }

    /**
     * Returns true if writing these locations might change the contents of the array that the given
     * array creation yields: its length or an element. Each evaluation of the creation yields a
     * fresh array, which no other code can have written, so its contents are determined by its
     * dimensions and initializers. Unlike {@link #valueMayChange}, this method does not consider
     * which array the creation yields, which differs at each evaluation.
     *
     * @param ac an array creation
     * @return true if writing these locations might change the contents of the array that {@code
     *     ac} yields
     */
    private boolean freshArrayContentsMayChange(ArrayCreation ac) {
      for (JavaExpression dimension : ac.getDimensions()) {
        if (dimension != null && valueMayChange(dimension, false)) {
          return true;
        }
      }
      for (JavaExpression initializer : ac.getInitializers()) {
        if (valueMayChange(initializer, false)) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns true if these locations might include a field or an array element.
     *
     * @return true if these locations might include a field or an array element
     */
    private boolean mayWriteHeap() {
      return anyHeapLocation
          || !fields.isEmpty()
          || !arrayElements.isEmpty()
          || !sideEffectsOnlyWrites.isEmpty();
    }

    /**
     * Returns true if the result of the string conversion of a value of the given type might depend
     * on a field or an array element. That is the case if the conversion calls {@code toString()}
     * on an object that might be mutable: not a {@code String} or a boxed primitive. The values of
     * a type variable such as {@code T extends Integer} are boxed primitives (see {@link
     * TypesUtils#isUnboxable}).
     *
     * @param type the type of an operand of a string concatenation
     * @return true if the string conversion of a value of {@code type} might read the heap
     */
    private boolean toStringMayReadHeap(TypeMirror type) {
      return callsToString(type) && !TypesUtils.isUnboxable(type, analysis.getTypes());
    }

    /**
     * Returns true if these locations might include the field that {@code fa} denotes.
     *
     * @param fa a field access
     * @return true if these locations might include the field that {@code fa} denotes
     */
    private boolean mayWriteField(FieldAccess fa) {
      return (anyHeapLocation && !fa.isFinal()) || fieldsMayInclude(fa);
    }

    /**
     * Returns true if the explicitly-written fields among these locations, or the writes of a call
     * to a method that has a {@code @SideEffectsOnly} annotation, might include the field that
     * {@code fa} denotes.
     *
     * @param fa a field access
     * @return true if {@link #fields} or {@link #sideEffectsOnlyWrites} might include the field
     *     that {@code fa} denotes
     */
    private boolean fieldsMayInclude(FieldAccess fa) {
      return explicitFieldsMayInclude(fa) || sideEffectsOnlyMayIncludeField(fa);
    }

    /**
     * Returns true if the explicitly-written fields among these locations (that is, {@link
     * #fields}, which assignments, compound assignments, increments, and decrements write) might
     * include the field that {@code fa} denotes.
     *
     * @param fa a field access
     * @return true if {@link #fields} might include the field that {@code fa} denotes
     */
    private boolean explicitFieldsMayInclude(FieldAccess fa) {
      for (FieldAccess field : fields) {
        if (mayBeSameField(field, fa)) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns true if the writes of a call to a method that has a {@code @SideEffectsOnly}
     * annotation (that is, {@link #sideEffectsOnlyWrites}) might include the field that {@code fa}
     * denotes.
     *
     * @param fa a field access
     * @return true if {@link #sideEffectsOnlyWrites} might include the field that {@code fa}
     *     denotes
     */
    private boolean sideEffectsOnlyMayIncludeField(FieldAccess fa) {
      if (!fa.isFinal()) {
        for (JavaExpression seOnlyExpr : sideEffectsOnlyWrites) {
          if (sideEffectsOnlyMayWrite(fa, seOnlyExpr)) {
            return true;
          }
        }
      }
      return false;
    }

    /**
     * Returns true if a call that side-effects only the given expression might write the field or
     * array element that {@code location} denotes.
     *
     * <p>If {@code seOnlyExpr} designates a location (see {@link
     * CFAbstractAnalysis#designatesSideEffectedObject}), the call might reassign that location, and
     * might write any location that might change the value of an expression that it side-effects
     * (see {@link CFAbstractStore#sideEffectsOnlyMayChangeValue}). If {@code seOnlyExpr} designates
     * an object, as {@code h.box} does for {@code #1} at a call {@code touch(h.box)}, the call
     * might write the fields and elements of that object and of objects reached through it, but not
     * the location that holds it unless it reaches that location through the object.
     *
     * <p>The analysis does not determine which objects are reached through an object: for example,
     * {@code h.box} might have a field that refers back to {@code h}, through which the call might
     * reassign {@code h.box}. Therefore, this method treats an expression that designates an object
     * like one that designates a location, unless the object reaches no mutable object other than
     * itself (see {@link #reachesNoOtherMutableObject}) or is a fresh array that can hold no
     * existing object (see {@link #reachesNoExistingObject}). For such an object, the call writes
     * only the object itself, so this method checks only whether the object might hold {@code
     * location} (see {@link CFAbstractStore#sideEffectedObjectMayHoldLocation}).
     *
     * <p>Nor does the analysis determine which expressions denote an object that is reached through
     * {@code seOnlyExpr}: after {@code c = a.inner}, a call that side-effects {@code a} might write
     * {@code c.item}. Therefore, if {@code seOnlyExpr} might reach a mutable object other than
     * itself, this method returns true for every field of an object and every array element. It
     * uses {@link CFAbstractStore#sideEffectsOnlyMayChangeValue} only when the call cannot reach
     * any other mutable object, as for a write to a primitive field.
     *
     * <p>If {@code seOnlyExpr} is a class literal, as for {@code @SideEffectsOnly("State.class")},
     * then the call might write the static fields of the class and every object that is reached
     * through them. The instance fields of the class do not matter: a final class {@code State}
     * that has no instance fields might have a static field that refers to the object that holds
     * {@code location}. See {@link #staticMembersReachNoMutableObject}.
     *
     * @param location a field access or an array access
     * @param seOnlyExpr an expression that a call side-effects
     * @return true if the call might write the location that {@code location} denotes
     */
    private boolean sideEffectsOnlyMayWrite(JavaExpression location, JavaExpression seOnlyExpr) {
      boolean isClassName = seOnlyExpr instanceof ClassName;
      // True if the call writes no object that `seOnlyExpr` reaches, other than the object that
      // `seOnlyExpr` denotes, if any.  A fresh array that can hold no existing object, as `new
      // Object[0]` cannot, reaches only itself, which no location in the comparison denotes.
      boolean writesOnlyItself =
          isClassName
              ? staticMembersReachNoMutableObject(seOnlyExpr.getType())
              : (reachesNoOtherMutableObject(seOnlyExpr.getType())
                  || (seOnlyExpr instanceof ArrayCreation arrayCreation
                      && reachesNoExistingObject(arrayCreation)));
      // A class name denotes no object that holds a location.  The code below handles the static
      // fields of the class, including an access of one through a subclass.
      if (!isClassName && writesOnlyItself && analysis.designatesSideEffectedObject(seOnlyExpr)) {
        return CFAbstractStore.sideEffectedObjectMayHoldLocation(analysis, location, seOnlyExpr);
      }
      if (location instanceof FieldAccess fa
          && seOnlyExpr instanceof FieldAccess seOnlyField
          && mayBeSameField(seOnlyField, fa)) {
        return true;
      }
      if (location instanceof ArrayAccess aa
          && seOnlyExpr instanceof ArrayAccess seOnlyElement
          && mayBeSameElement(seOnlyElement, aa)) {
        return true;
      }
      if (!writesOnlyItself && !(location instanceof FieldAccess field && field.isStatic())) {
        // The call might modify an object that is reached through `seOnlyExpr`, and that
        // `location` accesses without going through `seOnlyExpr` or an alias of it, as `c.item`
        // does after `c = a.inner` for a call that side-effects `a`.
        // `CFAbstractStore.sideEffectsOnlyMayChangeValue` does not account for such an object, so
        // its negative result is inconclusive.  A static field is not part of any object.
        return true;
      }
      return CFAbstractStore.sideEffectsOnlyMayChangeValue(
          analysis, location, Collections.singletonList(seOnlyExpr));
    }

    /**
     * Returns true if no mutable object is reached through the static fields that the given class
     * declares or through its static methods: if each of the fields is of a primitive or an
     * immutable final JDK type (see {@link CFAbstractTransfer#isImmutableWithSubtypes}), and no
     * static method is a getter for a mutable object (see {@link #mayReturnReachedObject}). Then a
     * call that side-effects only the class writes only those static fields. A final static field
     * matters too: the call cannot reassign it, but might write the object that it refers to.
     *
     * @param type the type that a class literal names
     * @return true if no static field or static getter of {@code type} might yield a mutable object
     */
    private boolean staticMembersReachNoMutableObject(TypeMirror type) {
      TypeElement element = TypesUtils.getTypeElement(type);
      if (element == null) {
        // A primitive type has no static fields.
        return true;
      }
      for (VariableElement field : ElementFilter.fieldsIn(element.getEnclosedElements())) {
        if (ElementUtils.isStatic(field) && !isImmutableWithSubtypes(field.asType())) {
          return false;
        }
      }
      return !hasGetterForMutableObject(element, true);
    }

    /**
     * Returns true if the given class has, or inherits from a class or interface other than {@code
     * Object}, a static (if {@code isStatic} is true) or instance (otherwise) method that is a
     * getter for a mutable object (see {@link #mayReturnReachedObject}).
     *
     * @param element a class or interface
     * @param isStatic whether to examine the static methods or the instance methods
     * @return true if {@code element} has a getter for a mutable object
     */
    private boolean hasGetterForMutableObject(TypeElement element, boolean isStatic) {
      for (ExecutableElement method :
          ElementUtils.getAllMethodsIn(element, analysis.getEnv().getElementUtils())) {
        if (ElementUtils.isStatic(method) == isStatic
            // `Object.clone()` returns a fresh object, and `Object.getClass()` a `Class` object.
            && !TypesUtils.isObject(method.getEnclosingElement().asType())
            && mayReturnReachedObject(method)) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns true if the given method is side-effect-free and might return a mutable object. The
     * declaration of a {@code @SideEffectsOnly} method may modify the result of such a method: the
     * result is assumed to be reached through the method's receiver, or its class if it is static
     * (see {@link JavaExpression#containsAsReceiver}). For example, if {@code owner()} is
     * side-effect-free, then {@code @SideEffectsOnly("#1")} permits {@code token.owner().item =
     * null} for the formal parameter {@code token}. No field of the receiver need refer to the
     * result, which might be the value of a static field of any class.
     *
     * @param method a method
     * @return true if {@code method} is side-effect-free and might return a mutable object
     */
    private boolean mayReturnReachedObject(ExecutableElement method) {
      TypeMirror returnType = method.getReturnType();
      return returnType.getKind() != TypeKind.VOID
          && mayBeMutable(returnType)
          && analysis.getTypeFactory().isSideEffectFree(method);
    }

    /**
     * Returns true if a value of the given type reaches no mutable object other than itself: if it
     * is a primitive, null, an immutable final JDK type such as {@code String}, or an array whose
     * elements are of a primitive or an immutable final JDK type, such as {@code int[]} (see {@link
     * CFAbstractTransfer#isImmutableWithSubtypes}). A call that side-effects such a value cannot
     * reach, and so cannot write, a location of any other object.
     *
     * <p>Also returns true for a final class that is top-level or a static member, each of whose
     * instance fields, including inherited ones, is of a primitive or an immutable final JDK type
     * (see {@link #hasOnlyImmutableInstanceFields}), and that has no getter for a mutable object
     * (see {@link #hasGetterForMutableObject}), such as a final class {@code Token} whose only
     * member is an {@code int} field.
     *
     * <p>Returns false for every other type, including an array of arrays such as {@code int[][]},
     * whose rows are other mutable objects, a non-final immutable JDK class such as {@code
     * BigInteger}, and a non-final user-defined class, even one whose fields are all primitives: an
     * object of a subclass might have a field that refers to any object.
     *
     * @param type the type of an expression that a call side-effects
     * @return true if a value of {@code type} reaches no mutable object other than itself
     */
    private boolean reachesNoOtherMutableObject(TypeMirror type) {
      if (type.getKind() == TypeKind.NULL || isImmutableWithSubtypes(type)) {
        return true;
      }
      if (type.getKind() == TypeKind.ARRAY) {
        return isImmutableWithSubtypes(((ArrayType) type).getComponentType());
      }
      if (type.getKind() != TypeKind.DECLARED) {
        return false;
      }
      TypeElement element = (TypeElement) ((DeclaredType) type).asElement();
      return hasOnlyImmutableInstanceFields(element) && !hasGetterForMutableObject(element, false);
    }

    /**
     * Returns true if the given class is final, it and each of its superclasses is top-level or a
     * static member, and each of its instance fields, including those that it inherits, is of a
     * primitive or an immutable final JDK type (see {@link
     * CFAbstractTransfer#isImmutableWithSubtypes}). An object of such a class refers to no mutable
     * object through its fields. An inner, local, or anonymous class is excluded, because it might
     * refer to an enclosing instance or to captured variables through fields that are not declared
     * in source code.
     *
     * @param element a class or interface
     * @return true if every object of {@code element} refers to no mutable object through its
     *     fields
     */
    private boolean hasOnlyImmutableInstanceFields(TypeElement element) {
      if (!element.getKind().isClass() || !element.getModifiers().contains(Modifier.FINAL)) {
        return false;
      }
      for (TypeElement current = element;
          current != null;
          current = TypesUtils.getTypeElement(current.getSuperclass())) {
        // A superclass, too, might be an inner class.
        if (!(current.getNestingKind() == NestingKind.TOP_LEVEL
            || (current.getNestingKind() == NestingKind.MEMBER
                && current.getModifiers().contains(Modifier.STATIC)))) {
          return false;
        }
        for (VariableElement field : ElementFilter.fieldsIn(current.getEnclosedElements())) {
          if (!ElementUtils.isStatic(field) && !isImmutableWithSubtypes(field.asType())) {
            return false;
          }
        }
      }
      return true;
    }

    /**
     * Returns true if the fresh array that the given array creation yields can hold no existing
     * mutable object, neither initially nor during a call that side-effects it, so that the call
     * reaches no object that existed before the call. That is the case if the array has no
     * elements, as for {@code new Object[0]} and {@code new Object[] {}}, or if its elements are of
     * a primitive or an immutable final JDK type (see {@link
     * CFAbstractTransfer#isImmutableWithSubtypes}), as for {@code new int[3]} and {@code new
     * String[] {s}}.
     *
     * <p>It is not the case for any other array, even one that initially holds only null or fresh
     * arrays, such as {@code new Object[] {null}} or {@code new Object[2][3]}: the call might store
     * an existing object in the array, such as one that it receives as another argument, and then
     * modify that object through the array. A {@code @SideEffectsOnly("#1")} annotation permits
     * {@code array[0] = h; array[0].item = null;}, because both writes are rooted at the array.
     *
     * @param arrayCreation an array creation that a call side-effects
     * @return true if the fresh array that {@code arrayCreation} yields can hold no existing
     *     mutable object
     */
    private boolean reachesNoExistingObject(ArrayCreation arrayCreation) {
      TypeMirror arrayType = arrayCreation.getType();
      if (arrayType.getKind() == TypeKind.ARRAY
          && isImmutableWithSubtypes(((ArrayType) arrayType).getComponentType())) {
        return true;
      }
      List<@Nullable JavaExpression> dimensions = arrayCreation.getDimensions();
      if (dimensions.isEmpty()) {
        return arrayCreation.getInitializers().isEmpty();
      }
      return dimensions.get(0) instanceof ValueLiteral length
          && length.getValue() instanceof Integer i
          && i == 0;
    }

    /**
     * Returns true if the two field accesses might denote the same field of the same object.
     *
     * @param written a field access that is written
     * @param fa a field access
     * @return true if {@code written} and {@code fa} might denote the same location
     */
    private boolean mayBeSameField(FieldAccess written, FieldAccess fa) {
      // A static field is the same location regardless of the receiver.  Do not check whether the
      // receivers can alias:  two subclasses that inherit the static field, such as `Left` in
      // `Left.f` and `Right` in `Right.f`, are not related by subtyping.
      return written.getField().equals(fa.getField())
          && (fa.isStatic() || analysis.canAlias(written.getReceiver(), fa.getReceiver()));
    }

    /**
     * Returns true if these locations might include the array element that {@code aa} denotes.
     *
     * @param aa an array access
     * @return true if these locations might include the array element that {@code aa} denotes
     */
    private boolean mayWriteArrayElement(ArrayAccess aa) {
      if (anyHeapLocation) {
        return true;
      }
      for (ArrayAccess arrayElement : arrayElements) {
        if (mayBeSameElement(arrayElement, aa)
            && (arrayElementValueType == null
                || mayHoldValueOfType(aa.getType(), arrayElementValueType))) {
          return true;
        }
      }
      for (JavaExpression seOnlyExpr : sideEffectsOnlyWrites) {
        // Unlike `CFAbstractStore`, which does not discard the refinement of `a[i]` after a call
        // that side-effects only `a[0]`, treat an array access like a written array element.
        if (sideEffectsOnlyMayWrite(aa, seOnlyExpr)) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns true if an element of type {@code elementType} might hold a non-null value of type
     * {@code valueType}. For example, an element of an {@code Object[][]}, whose type is {@code
     * Object[]}, cannot hold a {@code String}. If an {@code Object[]} is the same array as an
     * {@code Object[][]}, then storing a {@code String} into it throws {@code ArrayStoreException}.
     *
     * @param elementType the type of an array element
     * @param valueType the type of a value that is stored into an array element
     * @return true if the element might hold a non-null value of type {@code valueType}
     */
    private boolean mayHoldValueOfType(TypeMirror elementType, TypeMirror valueType) {
      return elementType.getKind().isPrimitive()
          || valueType.getKind().isPrimitive()
          || TypesUtils.canAlias(elementType, valueType, analysis.getTypes())
          || mayHaveCommonSubtype(elementType, valueType);
    }

    /**
     * Returns true if the two array accesses might denote the same element of the same array.
     *
     * @param written an array access that is written
     * @param aa an array access
     * @return true if {@code written} and {@code aa} might denote the same location
     */
    private boolean mayBeSameElement(ArrayAccess written, ArrayAccess aa) {
      Long index = constantIndex(aa.getIndex());
      Long writtenIndex = constantIndex(written.getIndex());
      if (index != null && writtenIndex != null && !index.equals(writtenIndex)) {
        // Distinct constant indices denote distinct elements, even of the same array.
        return false;
      }
      return mayBeSameObject(written.getArray(), aa.getArray());
    }

    /**
     * Returns the value of the given array index if it is an integral or character literal, or null
     * otherwise.
     *
     * @param index an array index
     * @return the value of {@code index} if it is a literal, or null
     */
    private @Nullable Long constantIndex(JavaExpression index) {
      if (index instanceof ValueLiteral literal) {
        Object value = literal.getValue();
        if (value instanceof Integer
            || value instanceof Long
            || value instanceof Short
            || value instanceof Byte) {
          return ((Number) value).longValue();
        } else if (value instanceof Character c) {
          return (long) c.charValue();
        }
      }
      return null;
    }
  }

  @Override
  public TransferResult<V, S> visitAssignment(AssignmentNode n, TransferInput<V, S> in) {
    Node lhs = n.getTarget();
    Node rhs = n.getExpression();

    V rhsValue = in.getValueOfSubNode(rhs);

    Tree lhsTree = lhs.getTree();
    if (lhsTree != null && shouldPerformWholeProgramInference(n.getTree(), lhsTree)) {
      WholeProgramInference wpi = analysis.atypeFactory.getWholeProgramInference();
      assert wpi != null
          : "@AssumeAssertion(nullness): shouldPerformWholeProgramInference returned true";
      // Fields defined in interfaces are LocalVariableNodes with ElementKind of FIELD.
      if (lhs instanceof FieldAccessNode
          || (lhs instanceof LocalVariableNode lhsLvn
              && lhsLvn.getElement().getKind() == ElementKind.FIELD)) {
        // Updates inferred field type
        wpi.updateFromFieldAssignment(lhs, rhs);
      } else if (lhs instanceof LocalVariableNode lhsLvn2
          && lhsLvn2.getElement().getKind() == ElementKind.PARAMETER) {
        // lhs is a formal parameter of some method
        VariableElement param = lhsLvn2.getElement();
        wpi.updateFromFormalParameterAssignment(lhsLvn2, rhs, param);
      }
    }

    if (n.isSynthetic() && in.containsTwoStores()) {
      // This is a synthetic assignment node created for a ternary expression. In this case
      // the `then` and `else` store are not merged.
      S thenStore = in.getThenStore();
      S elseStore = in.getElseStore();
      @Nullable V thenValue = processCommonAssignment(in, n, lhs, rhs, thenStore, rhsValue);
      @Nullable V elseValue = processCommonAssignment(in, n, lhs, rhs, elseStore, rhsValue);
      @Nullable V targetValue =
          (thenValue == null || elseValue == null) ? null : thenValue.leastUpperBound(elseValue);
      return new ConditionalTransferResult<>(
          finishValue(targetValue, thenStore, elseStore), thenStore, elseStore);
    } else {
      S store = in.getRegularStore();
      @Nullable V targetValue = processCommonAssignment(in, n, lhs, rhs, store, rhsValue);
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
      MethodTree enclosingMethodTree = analysis.getEnclosingMethod(n.getTree());
      // They are null e.g. if this is a return statement in a lambda.
      if (classTree == null || enclosingMethodTree == null) {
        return result;
      }
      ClassSymbol classSymbol = (ClassSymbol) TreeUtils.elementFromDeclaration(classTree);
      assert classSymbol != null : "@AssumeAssertion(nullness): a class declaration has an element";

      ExecutableElement methodElem = TreeUtils.elementFromDeclaration(enclosingMethodTree);
      assert methodElem != null : "@AssumeAssertion(nullness): a method declaration has an element";

      Map<AnnotatedDeclaredType, ExecutableElement> overriddenMethods =
          AnnotatedTypes.overriddenMethods(
              analysis.atypeFactory.getElementUtils(), analysis.atypeFactory, methodElem);

      // Updates the inferred return type of the method
      WholeProgramInference wpi = analysis.atypeFactory.getWholeProgramInference();
      assert wpi != null
          : "@AssumeAssertion(nullness): shouldPerformWholeProgramInference returned true";
      wpi.updateFromReturn(n, classSymbol, enclosingMethodTree, overriddenMethods);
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
   * Returns the right-hand side of the given assignment, as written in source code. This differs
   * from the tree of {@code n.getExpression()} when the CFG replaces the right-hand side by a
   * synthetic expression. For example, the CFG translates the postfix increment in {@code a[i] =
   * i++} into a read of a synthetic temporary variable, whose tree does not contain {@code i++}.
   *
   * @param n an assignment node
   * @return the right-hand side of {@code n} as written in source code, or the tree of {@code
   *     n.getExpression()} if {@code n} does not correspond to a source assignment or compound
   *     assignment
   */
  private static @Nullable Tree sourceRhsTree(AssignmentNode n) {
    Tree tree = n.getTree();
    if (tree instanceof AssignmentTree assignmentTree) {
      return assignmentTree.getExpression();
    } else if (tree instanceof CompoundAssignmentTree compoundAssignmentTree) {
      return compoundAssignmentTree.getExpression();
    } else {
      return n.getExpression().getTree();
    }
  }

  /**
   * Updates the store for an assignment, as {@link #processCommonAssignment(TransferInput,
   * AssignmentNode, Node, Node, CFAbstractStore, CFAbstractValue)} does, but without accounting for
   * an assignment that might change the location that its target denotes.
   *
   * @param in the store(s) before the assignment
   * @param lhs the left-hand side of the assignment
   * @param rhs the right-hand side of the assignment
   * @param store the regular input store (from {@code in})
   * @param rhsValue the value of the right-hand side of the assignment, or null if it has none
   * @return the abstract value of the assignment expression, or null if it has none
   * @deprecated use {@link #processCommonAssignment(TransferInput, AssignmentNode, Node, Node,
   *     CFAbstractStore, CFAbstractValue)}. This method is final, because the framework does not
   *     call it; override the new method instead.
   */
  @Deprecated // 2026-12-11
  protected final @Nullable V processCommonAssignment(
      TransferInput<V, S> in, Node lhs, Node rhs, S store, @Nullable V rhsValue) {
    return updateStoreForAssignment(null, lhs, rhs, store, rhsValue);
  }

  /**
   * Determines the abstract value of the right-hand side and updates the store accordingly.
   *
   * <p>If the target is a local variable, a field, or an array element, this also removes from the
   * store each value that might name the target (see {@link
   * CFAbstractStore#removeValuesThatMightName}), or replaces it by the value that {@link
   * #valueNotNaming} returns, if that value has an annotation other than top. If {@code rhsValue}
   * itself might name the target (see {@link CFAbstractValue#mightName}), the target gets the value
   * that {@link #valueNotNaming} returns: the annotation names the target's value before the
   * assignment, but after the assignment the same text would name the new value. A self-assignment
   * to a pure target, such as {@code a = a}, does not change the target's value, so it neither
   * removes nor replaces the values that might name the target, and the target gets {@code
   * rhsValue}. The store is otherwise updated as for any assignment (see {@link
   * CFAbstractStore#updateForAssignment}), except as follows.
   *
   * <p>If the assignment might change the location that the target denotes (see {@link
   * #rhsMayRelocateTarget}), then after the assignment the target has the least upper bound of the
   * value that it would otherwise get and the value that the store had for the target before the
   * write (without facts that might name the target), or no value if either is missing. If the
   * write itself might change the location that the target denotes (see {@link
   * #ownWriteMayRelocateTarget}), then the target has no value after the assignment.
   *
   * @param in the store(s) before the assignment
   * @param assignment the assignment
   * @param lhs the left-hand side of the assignment
   * @param rhs the right-hand side of the assignment
   * @param store the regular input store (from {@code in})
   * @param rhsValue the value of the right-hand side of the assignment, or null if it has none
   * @return the abstract value of the assignment expression, or null if it has none. This is {@code
   *     rhsValue}, unless that might name the target, in which case it is the result of {@link
   *     #valueNotNaming}, or if that is null, {@code rhsValue} with each annotation that might name
   *     the target replaced by top. It is the value that the store holds for the target (except in
   *     the last case, where the store holds no value for the target), if the store retains a value
   *     for the target and the assignment does not change the location that the target denotes; the
   *     store might not retain a value, as for an array element under concurrent semantics.
   */
  protected @Nullable V processCommonAssignment(
      TransferInput<V, S> in,
      AssignmentNode assignment,
      Node lhs,
      Node rhs,
      S store,
      @Nullable V rhsValue) {
    return updateStoreForAssignment(assignment, lhs, rhs, store, rhsValue);
  }

  /**
   * Implements {@link #processCommonAssignment(TransferInput, AssignmentNode, Node, Node,
   * CFAbstractStore, CFAbstractValue)}.
   *
   * @param assignment the assignment, or null to not account for an assignment that might change
   *     the location that its target denotes
   * @param lhs the left-hand side of the assignment
   * @param rhs the right-hand side of the assignment
   * @param store the store to update
   * @param rhsValue the value of the right-hand side of the assignment, or null if it has none
   * @return the abstract value of the assignment expression, or null if it has none
   */
  private @Nullable V updateStoreForAssignment(
      @Nullable AssignmentNode assignment, Node lhs, Node rhs, S store, @Nullable V rhsValue) {

    @Nullable V targetValue = rhsValue;
    // The value of the assignment expression.  It differs from targetValue only if targetValue is
    // null because valueNotNaming returned null.
    @Nullable V assignmentValue = rhsValue;
    JavaExpression target = JavaExpression.fromNode(lhs);
    // null for an array element
    VariableElement variable =
        target instanceof LocalVariable localVariable
            ? localVariable.getElement()
            : target instanceof FieldAccess fieldAccess ? fieldAccess.getField() : null;
    DependentTypesHelper dependentTypesHelper = analysis.getTypeFactory().getDependentTypesHelper();
    if ((target instanceof LocalVariable
            || target instanceof FieldAccess
            || target instanceof ArrayAccess)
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

    boolean mayRelocateTarget = assignment != null && rhsMayRelocateTarget(assignment);
    // The value, after the rhs is evaluated, of the location that `lhs` denotes then.  The rhs
    // might have established it, as by a postcondition of a method that it calls.  If the write
    // itself might change the location that `lhs` denotes, as in `p.next.next = v`, then that value
    // is about a location that `lhs` might not denote after the assignment, and that the write did
    // not change.  This reads the store after the code above has removed the facts that might name
    // the assigned variable, because the write makes such facts stale.
    @Nullable V valueBeforeWrite =
        assignment == null || !mayRelocateTarget || ownWriteMayRelocateTarget(assignment)
            ? null
            : store.getValue(target);

    // update information in the store
    store.updateForAssignment(lhs, targetValue);
    if (mayRelocateTarget) {
      // After the assignment, `lhs` might denote a different location than the one that was
      // assigned.  The call above used `targetValue` to update information about locations that
      // might alias the assigned one.  Now replace the value it recorded for `lhs`.  The location
      // that `lhs` denotes after the assignment either is the assigned one, which holds the value
      // of the rhs, or is another one, which the write did not change.
      store.clearValue(target);
      if (valueBeforeWrite != null && targetValue != null) {
        store.insertValue(target, valueBeforeWrite.leastUpperBound(targetValue));
      }
    }
    return assignmentValue;
  }

  /**
   * The assignment for which {@link #rhsMayRelocateTarget} most recently computed its result, or
   * null if it has computed none. The result is cached because the method is called more than once
   * for an assignment: for each store, and by subclasses.
   */
  private @Nullable AssignmentNode rhsMayRelocateTargetCacheKey = null;

  /** The result of {@link #rhsMayRelocateTarget} for {@link #rhsMayRelocateTargetCacheKey}. */
  private boolean rhsMayRelocateTargetCacheValue = false;

  /**
   * Returns true if evaluating the right-hand side of the given assignment, or the write that the
   * assignment performs, might change the receiver or index of its target, as in {@code n.next = (n
   * = o)}. A method call that is not side-effect-free might change a field or array element in the
   * receiver or index (see {@link WrittenLocations}), as in {@code global.next = reassignGlobal()}.
   * Java evaluates the receiver and index of the target before the right-hand side, so in that case
   * the assignment stores into a location that the target no longer denotes after the assignment.
   * The write itself might also change the receiver or index of the target, as in {@code
   * p.next.next = v} if {@code p.next} might be {@code p} (see {@link #ownWriteMayRelocateTarget}).
   * So might evaluating a later part of the target, as {@code reset()} might change {@code this.a}
   * in {@code this.a[reset().ZERO] = v}.
   *
   * <p>The right-hand side is the one written in source code (see {@code sourceRhsTree}). For a
   * {@code +=} string concatenation, it also includes the string conversions, which might call
   * {@code toString()} after the receiver and index of the target are evaluated.
   *
   * @param assignment an assignment
   * @return true if evaluating the right-hand side of {@code assignment}, or the write that it
   *     performs, might change the location that its target denotes
   */
  @SuppressWarnings("interning:not.interned") // reference equality of nodes, for caching
  protected boolean rhsMayRelocateTarget(AssignmentNode assignment) {
    if (assignment != rhsMayRelocateTargetCacheKey) {
      rhsMayRelocateTargetCacheValue = computeRhsMayRelocateTarget(assignment);
      rhsMayRelocateTargetCacheKey = assignment;
    }
    return rhsMayRelocateTargetCacheValue;
  }

  /**
   * Returns the result of {@link #rhsMayRelocateTarget}, without using the cache.
   *
   * @param assignment an assignment
   * @return true if evaluating the right-hand side of {@code assignment} might change the location
   *     that its target denotes
   */
  private boolean computeRhsMayRelocateTarget(AssignmentNode assignment) {
    Node lhs = assignment.getTarget();
    if (lhs instanceof LocalVariableNode) {
      return false;
    }
    if (JavaExpression.fromNode(lhs) instanceof FieldAccess fa
        && (fa.getReceiver() instanceof ThisReference || fa.getReceiver() instanceof ClassName)) {
      // No code can change the receiver `this` or a class name, so the target always denotes the
      // assigned field.  Returning early avoids scanning the right-hand side, which would take
      // quadratic time for a chain such as `this.f = this.f = ... = value`.
      return false;
    }
    WrittenLocations written = new WrittenLocations();
    // Java evaluates the parts of the target from left to right, so a later part of the target
    // might change an earlier one, as `reset()` might change `this.a` in `this.a[reset().ZERO] =
    // v`, where `ZERO` is a static field.  Writes that precede all the reads of the target do not
    // matter, as those of `reset()` in `reset().holder.item = v`, where `holder` is a static field
    // (see `scanTargetAfterFirstRead`).
    Tree lhsTree = lhs.getTree();
    if (lhsTree instanceof ExpressionTree lhsExpressionTree) {
      scanTargetAfterFirstRead(written, lhsExpressionTree);
    } else if (lhsTree != null) {
      written.scan(lhsTree, null);
    }
    Tree rhsTree = sourceRhsTree(assignment);
    if (rhsTree != null) {
      written.scan(rhsTree, null);
    }
    if (assignment.getTree() instanceof CompoundAssignmentTree compoundAssignmentTree
        && compoundAssignmentTree.getKind() == Tree.Kind.PLUS_ASSIGNMENT) {
      written.addStringConversions(
          compoundAssignmentTree.getVariable(), compoundAssignmentTree.getExpression());
    }
    // Normalize constant indices, as `WrittenLocations.add` does for the written locations, so that
    // a write to `a[1]` does not relocate the target `a[0 + 0]`.
    return written.mayChange(withConstantIndex(JavaExpression.fromNode(lhs), lhs.getTree()), true)
        || ownWriteMayRelocateTarget(assignment);
  }

  /**
   * Adds to {@code written} the writes that evaluating the given target of an assignment performs,
   * except those that precede every read that locates the target. Java evaluates a target from left
   * to right, so the first part that it evaluates is the innermost receiver or array, as {@code
   * this} is in {@code this.a[reset().ZERO]}. If that part is the qualifier of a static field, as
   * {@code reset()} is in {@code reset().holder.item} where {@code holder} is a static field, then
   * Java evaluates the qualifier before it reads anything to locate the target, and the expression
   * for the target ({@code C.holder.item}) does not contain the qualifier. So the writes of the
   * qualifier do not change which location the target denotes. By contrast, in {@code
   * this.a[reset().ZERO]}, Java reads {@code this.a} before it calls {@code reset()}, so the writes
   * of {@code reset()} matter.
   *
   * @param written the locations that are written, which this method side-effects
   * @param target the target of an assignment
   */
  private void scanTargetAfterFirstRead(WrittenLocations written, ExpressionTree target) {
    ExpressionTree tree = TreeUtils.withoutParens(target);
    if (tree instanceof MemberSelectTree select) {
      if (ElementUtils.isStatic(TreeUtils.elementFromUse(select))) {
        // The qualifier is evaluated before the static field is read, and no earlier part of the
        // target has been read.
        return;
      }
      scanTargetAfterFirstRead(written, select.getExpression());
    } else if (tree instanceof ArrayAccessTree arrayAccess) {
      scanTargetAfterFirstRead(written, arrayAccess.getExpression());
      written.scan(arrayAccess.getIndex(), null);
    } else {
      written.scan(tree, null);
    }
  }

  /**
   * Returns true if the write that the given assignment performs might change the receiver or index
   * of its target. For example, if {@code p.next} is {@code p}, then {@code p.next.next = v} sets
   * {@code p.next} to {@code v}, so afterward {@code p.next.next} denotes {@code v.next}, not the
   * assigned location. The write does not change the value of the target itself after the
   * assignment, which is the assigned value if the target still denotes the assigned location.
   *
   * <p>The write to {@code m[0][0]} in {@code m[0][0] = v}, for an {@code Object[][] m}, might
   * change {@code m[0]}, because {@code m[0]} might be {@code m}. But it does not if {@code v} is a
   * {@code String}, which {@code m} cannot hold. If {@code v} is null, then the write might set
   * {@code m[0]} to null, but then {@code m[0][0]} has no value, because evaluating it throws
   * {@code NullPointerException}. So this method disregards such a write. The exception is a target
   * that contains a method call, such as {@code a[f(b[0])]}, because evaluating {@code f(null)}
   * might yield the index of a different element.
   *
   * <p>A self-assignment, such as {@code p.next.next = p.next.next}, changes no value (see {@link
   * #isSelfAssignment}), so this method returns false for it.
   *
   * @param assignment an assignment
   * @return true if the write that {@code assignment} performs might change the location that its
   *     target denotes
   */
  private boolean ownWriteMayRelocateTarget(AssignmentNode assignment) {
    Node lhs = assignment.getTarget();
    if (lhs instanceof LocalVariableNode) {
      return false;
    }
    JavaExpression lhsExpr = JavaExpression.fromNode(lhs);
    if (isSelfAssignment(lhsExpr, lhs, assignment.getExpression())) {
      return false;
    }
    WrittenLocations written =
        new WrittenLocations(
            lhsExpr.containsOfClass(MethodCall.class)
                ? null
                : assignment.getExpression().getType());
    written.add(lhsExpr, lhs.getTree());
    return written.mayChange(withConstantIndex(lhsExpr, lhs.getTree()), true);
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
   * @param variable a local variable (including a formal parameter) or a field that is assigned, or
   *     null if an array element is assigned
   * @param path the location of the assignment, at which to parse the expressions in the
   *     annotations, or null if it is not known
   * @return {@code value}, with each annotation that might name {@code variable} replaced by top,
   *     or null if no such value can be created
   */
  private @Nullable V withTopForNaming(
      V value, @Nullable VariableElement variable, @Nullable TreePath path) {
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
  protected boolean isSelfAssignment(JavaExpression target, Node lhs, Node rhs) {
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
   * @param variable a local variable (including a formal parameter) or a field that is assigned, or
   *     null if an array element is assigned
   * @param path the location of the assignment, at which to parse the expressions in the
   *     annotations, or null if it is not known
   * @return a supertype of {@code value} that does not name {@code variable} and that is
   *     informative, or null
   */
  private @Nullable V informativeValueNotNaming(
      V value, @Nullable VariableElement variable, @Nullable TreePath path) {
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
   * @param variable a local variable (including a formal parameter) or a field that is assigned, or
   *     null if an array element is assigned
   * @param path the location of the assignment, at which to parse the expressions in the
   *     annotations, or null if it is not known
   * @return a supertype of {@code value} that does not name {@code variable}, or null
   */
  protected @Nullable V valueNotNaming(
      V value, @Nullable VariableElement variable, @Nullable TreePath path) {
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

    store.updateForMethodCall(n, unadaptedValue);

    // add new information based on postcondition
    processPostconditions(n, store, method, invocationTree);

    S thenStore = store;
    S elseStore = thenStore.copy();

    // add new information based on conditional postcondition
    processConditionalPostconditions(n, method, invocationTree, thenStore, elseStore);

    return new ConditionalTransferResult<>(
        finishValue(resValue, thenStore, elseStore), thenStore, elseStore);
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
   * Parses the expression of a postcondition and viewpoint-adapts it to a method invocation.
   * Subclasses can override this method, for example to ignore casts at the call site.
   *
   * @param expressionString the postcondition's expression, as written at the declaration of the
   *     invoked method
   * @param invocationNode a method invocation
   * @return the postcondition's expression, viewpoint-adapted to {@code invocationNode}
   * @throws JavaExpressionParseException if {@code expressionString} cannot be parsed
   */
  protected JavaExpression postconditionExpressionAtInvocation(
      String expressionString, MethodInvocationNode invocationNode)
      throws JavaExpressionParseException {
    return StringToJavaExpression.atMethodInvocation(
        expressionString, invocationNode, analysis.checker);
  }

  /**
   * Viewpoint-adapts the annotation of a postcondition to an invocation.
   *
   * <p>A subclass can override this method to adapt the Java expressions within the annotation
   * differently than the expression that the postcondition is about.
   *
   * @param postcondition a postcondition of the invoked method or constructor
   * @param stringToJavaExpr a function that viewpoint-adapts an expression to the invocation
   * @param invocationNode a method call node or an object creation node
   * @return the annotation of {@code postcondition}, viewpoint-adapted to the invocation
   */
  protected AnnotationMirror viewpointAdaptPostconditionAnnotation(
      Contract postcondition, StringToJavaExpression stringToJavaExpr, Node invocationNode) {
    return postcondition.viewpointAdaptDependentTypeAnnotation(
        analysis.atypeFactory, stringToJavaExpr, /* errorTree= */ null);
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
      stringToJavaExpr = stringExpr -> postconditionExpressionAtInvocation(stringExpr, min);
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
          viewpointAdaptPostconditionAnnotation(p, stringToJavaExpr, invocationNode);

      String expressionString = p.expressionString;
      try {
        if (invocationNode instanceof ObjectCreationNode) {
          // For an anonymous class, the contract is written on the super constructor.
          ExecutableElement constructor =
              TreeUtils.getSuperConstructor((NewClassTree) invocationTree);
          if (StringToJavaExpression.atMethodDecl(expressionString, constructor, analysis.checker)
              .containsObjectUnderConstruction(constructor)) {
            // No expression at the call site denotes the new object.  Viewpoint adaptation would
            // yield an expression about the caller's `this` or about the enclosing instance.
            continue;
          }
        }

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
    TransferResult<V, S> lubResult = null;
    // Case operands are the case constants. For example, A, B and C in case A, B, C:.
    // This method refines the type of the selector expression and the synthetic variable that
    // represents the selector expression to the type of the case constant if it is more
    // precise.
    // If there are multiple case constants then a new store is created for each case constant
    // and then they are lubbed. This method returns the lubbed result.
    // The case compares the case constant to the value that the selector expression had when it
    // was evaluated.  If an earlier case might have written a location since then, then a part of
    // the selector expression might not have that value any more, so only the parts that the
    // writes cannot change are refined, as is the synthetic variable.
    WrittenLocations earlierWrites = earlierCasesWrites(n);
    for (Node caseOperand : n.getCaseOperands()) {
      TransferResult<V, S> result =
          new ConditionalTransferResult<>(
              finishValue(null, store), in.getThenStore().copy(), in.getElseStore().copy(), false);
      V caseValue = in.getValueOfSubNode(caseOperand);
      AssignmentNode assign = n.getSwitchOperand();
      V switchValue = store.getValue(JavaExpression.fromNode(assign.getTarget()));
      Node selector = assign.getExpression();
      if (earlierWrites != null && earlierWrites.isEmpty()) {
        result =
            strengthenAnnotationOfEqualTo(
                result, caseOperand, selector, caseValue, switchValue, false);
      } else if (earlierWrites != null) {
        // Refine the selector expression in a scratch result, and keep the refinement of each part
        // that the writes cannot change, as of a local variable that no guard assigns.
        TransferResult<V, S> refined =
            strengthenAnnotationOfEqualTo(
                new ConditionalTransferResult<>(
                    result.getResultValue(),
                    result.getThenStore().copy(),
                    result.getElseStore().copy(),
                    false),
                caseOperand,
                selector,
                caseValue,
                switchValue,
                false);
        for (Node part : nodesWithValueOf(selector)) {
          JavaExpression partExpr = JavaExpression.fromNode(part);
          // The store has no value for some expressions, such as a string concatenation.
          if (!CFAbstractStore.canInsertJavaExpression(partExpr)
              || earlierWrites.mayChange(partExpr, false)) {
            continue;
          }
          V refinedValue = refined.getThenStore().getValue(partExpr);
          if (refinedValue != null) {
            result.getThenStore().replaceValue(partExpr, refinedValue);
          }
        }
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
    return lubResult;
  }

  /**
   * Returns the locations that code that is evaluated after the selector expression of the switch
   * that contains the given case, and before the case compares its constants to the selector's
   * value, might write. That code is the guards and the record patterns (which call record
   * component accessors) of the earlier cases. For example, in {@code switch (f) { case String s
   * when (f = null) != null -> ...; case ... }}, a later case compares the value that {@code f} had
   * before the guard reassigned it.
   *
   * <p>Returns null if the switch or the case cannot be found, in which case any location might
   * have been written.
   *
   * @param n a case
   * @return the locations that the guards and record patterns of the earlier cases of the switch
   *     that contains {@code n} might write, or null if they are not known
   */
  @SuppressWarnings("interning:not.interned") // reference equality of trees
  private @Nullable WrittenLocations earlierCasesWrites(CaseNode n) {
    CaseTree caseTree = n.getTree();
    TreePath path = analysis.atypeFactory.getPath(caseTree);
    TreePath parentPath = path == null ? null : path.getParentPath();
    if (parentPath == null) {
      return null;
    }
    Tree switchTree = parentPath.getLeaf();
    List<? extends CaseTree> cases;
    if (switchTree instanceof SwitchTree switchStatement) {
      cases = switchStatement.getCases();
    } else if (switchTree instanceof SwitchExpressionTree switchExpression) {
      cases = switchExpression.getCases();
    } else {
      return null;
    }
    WrittenLocations writes = new WrittenLocations();
    for (CaseTree earlier : cases) {
      if (earlier == caseTree) {
        return writes;
      }
      ExpressionTree guard = CaseUtils.getGuard(earlier);
      if (guard != null) {
        writes.scan(guard, null);
      }
      for (Tree label : CaseUtils.getLabels(earlier)) {
        if (TreeUtils.isDeconstructionPatternTree(label)) {
          // Scanning a record pattern adds the writes of the record component accessors that
          // matching it calls.
          writes.scan(label, null);
        }
      }
    }
    return null;
  }

  /**
   * Returns the abstract value of {@code (value1, value2)} that is more specific. If the two are
   * incomparable, then {@code value1} is returned. If either is null, the other is returned.
   *
   * @param value1 an abstract value, or null
   * @param value2 another abstract value, or null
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
