package org.checkerframework.framework.flow;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.NewClassTree;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.basetype.BaseTypeVisitor;
import org.checkerframework.dataflow.analysis.ForwardAnalysisImpl;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.block.ExceptionBlock;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.ObjectCreationNode;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import org.checkerframework.framework.source.DiagMessage;
import org.checkerframework.framework.source.SourceChecker;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.TypeHierarchy;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * {@link CFAbstractAnalysis} is an extensible org.checkerframework.dataflow analysis for the
 * Checker Framework that tracks the annotations using a flow-sensitive analysis. It uses an {@link
 * AnnotatedTypeFactory} to provide checker-specific logic for how to combine types (e.g., what is
 * the type of a string concatenation, given the types of the two operands) and as an abstraction
 * function (e.g., determine the annotations on literals).
 *
 * <p>The purpose of this class is twofold: Firstly, it serves as a factory for abstract values,
 * stores, and the transfer function. Furthermore, it makes it easy for the transfer function and
 * the stores to access the {@link AnnotatedTypeFactory}, the qualifier hierarchy, etc.
 *
 * @param <V> the abstract value type to be tracked by the analysis
 * @param <S> the store type used in the analysis
 * @param <T> the transfer function type that is used to approximate run-time behavior
 */
public abstract class CFAbstractAnalysis<
        V extends CFAbstractValue<V>,
        S extends CFAbstractStore<V, S>,
        T extends CFAbstractTransfer<V, S, T>>
    extends ForwardAnalysisImpl<V, S, T> {
  /** The qualifier hierarchy for which to track annotations. */
  protected final QualifierHierarchy qualHierarchy;

  /** The type hierarchy. */
  protected final TypeHierarchy typeHierarchy;

  /**
   * The dependent type helper used to standardize both annotations belonging to the type hierarchy,
   * and contract expressions.
   */
  protected final DependentTypesHelper dependentTypesHelper;

  /** A type factory that can provide static type annotations for AST Trees. */
  protected final GenericAnnotatedTypeFactory<V, S, T, ? extends CFAbstractAnalysis<V, S, T>>
      atypeFactory;

  /** A checker that contains command-line arguments and other information. */
  protected final SourceChecker checker;

  /**
   * A triple of field, value corresponding to the annotations on its declared type, value of its
   * initializer. The value of the initializer is {@code null} if the field does not have one.
   *
   * @param <V> type of value
   * @param fieldDecl a field access that corresponds to the declaration of a field
   * @param declared the value corresponding to the annotations on the declared type of the field
   * @param initializer the value of the initializer of the field, or null if no initializer exists
   */
  public record FieldInitialValue<V extends CFAbstractValue<V>>(
      FieldAccess fieldDecl, V declared, @Nullable V initializer) {}

  /** Initial abstract types for fields. */
  protected final List<FieldInitialValue<V>> fieldValues;

  /** The associated processing environment. */
  protected final ProcessingEnvironment env;

  /** Instance of the types utility. */
  protected final Types types;

  /**
   * Cache for the {@code getSideEffectsOnlyExpressions} methods, which would otherwise re-parse the
   * annotation's expressions once per dataflow iteration per call site. A key that is mapped to
   * null stands for the null result, so test membership with {@link Map#containsKey} rather than
   * comparing the result of {@link Map#get} to null.
   *
   * <p>The keys are nodes of a single control flow graph, so {@link #performAnalysis} clears this.
   *
   * <p>This is an {@link IdentityHashMap} because the cached values are viewpoint-adapted to a
   * particular call site, but {@link MethodInvocationNode#equals} and {@link
   * ObjectCreationNode#equals} do not compare the call site's position in the program. Two call
   * sites that are equal in that sense need not adapt to the same expressions, so a hash map keyed
   * by {@code equals} could return one call site's expressions for another. The same node object is
   * passed on every dataflow iteration, so identity keys still hit.
   */
  private final IdentityHashMap<Node, @Nullable List<JavaExpression>>
      sideEffectsOnlyExpressionsCache = new IdentityHashMap<>();

  /**
   * Cache for {@link StringToJavaExpression#atMethodDecl}, as called by {@link
   * #parseSideEffectsOnlyExpression}. Parsing an expression in the scope of the method that
   * declares the {@code @SideEffectsOnly} annotation does not depend on the call site, so every
   * call to a given method can share one parse; only the subsequent viewpoint adaptation differs.
   *
   * <p>The parse resolves names with respect to the compilation unit that is being compiled, so
   * {@link #seOnlyParseCacheRoot} records that compilation unit and {@link
   * #parseSideEffectsOnlyExpression} discards the cache when it changes.
   *
   * <p>Expressions that fail to parse are not cached: the exception is reported once per call site,
   * and such expressions are rare.
   */
  private final Map<SeOnlyParseCacheKey, JavaExpression> seOnlyParseCache = new HashMap<>(2);

  /**
   * A key for {@link #seOnlyParseCache}: an expression of a {@code @SideEffectsOnly} annotation,
   * together with the method on whose declaration the annotation appears.
   *
   * @param declaringMethod the method on whose declaration the annotation appears
   * @param expression the expression as written in the annotation
   */
  private record SeOnlyParseCacheKey(ExecutableElement declaringMethod, String expression) {}

  /** The compilation unit for which {@link #seOnlyParseCache} holds; null if the cache is empty. */
  private @Nullable CompilationUnitTree seOnlyParseCacheRoot;

  /**
   * Creates a CFAbstractAnalysis.
   *
   * @param checker a checker that contains command-line arguments and other information
   * @param factory an annotated type factory to introduce type and dataflow rules
   * @param maxCountBeforeWidening number of times a block can be analyzed before widening
   */
  @SuppressWarnings("this-escape")
  protected CFAbstractAnalysis(
      BaseTypeChecker checker,
      GenericAnnotatedTypeFactory<V, S, T, ? extends CFAbstractAnalysis<V, S, T>> factory,
      int maxCountBeforeWidening) {
    super(maxCountBeforeWidening);
    env = checker.getProcessingEnvironment();
    types = env.getTypeUtils();
    qualHierarchy = factory.getQualifierHierarchy();
    typeHierarchy = factory.getTypeHierarchy();
    dependentTypesHelper = factory.getDependentTypesHelper();
    this.atypeFactory = factory;
    this.checker = checker;
    this.transferFunction = createTransferFunction();
    this.fieldValues = new ArrayList<>();
  }

  /**
   * Creates a CFAbstractAnalysis.
   *
   * @param checker a checker that contains command-line arguments and other information
   * @param factory an annotated type factory to introduce type and dataflow rules
   */
  protected CFAbstractAnalysis(
      BaseTypeChecker checker,
      GenericAnnotatedTypeFactory<V, S, T, ? extends CFAbstractAnalysis<V, S, T>> factory) {
    this(checker, factory, factory.getQualifierHierarchy().numberOfIterationsBeforeWidening());
  }

  /**
   * Analyzes the given control flow graph.
   *
   * @param cfg control flow graph to analyze
   * @param fieldValues initial values of the fields
   */
  public void performAnalysis(ControlFlowGraph cfg, List<FieldInitialValue<V>> fieldValues) {
    // Check before modifying any state that the running analysis uses.
    if (isRunning) {
      throw new BugInCF(
          "CFAbstractAnalysis::performAnalysis() shouldn't be called when the analysis is running.");
    }
    this.fieldValues.clear();
    this.fieldValues.addAll(fieldValues);
    // The cache's keys are nodes of the control flow graph that was analyzed previously.
    sideEffectsOnlyExpressionsCache.clear();
    super.performAnalysis(cfg);
  }

  /**
   * Returns the expressions that the invoked method side-effects (specified as arguments/elements
   * of {@code @SideEffectsOnly}), viewpoint-adapted to the given method invocation. Returns null if
   * the invoked method has no {@code @SideEffectsOnly} annotation.
   *
   * <p>Also returns null if any of the annotation's expressions cannot be parsed at the call site.
   * Null means "the method might side-effect anything", which is the conservative result; returning
   * a list that omits the unparseable expression would treat the method as side-effecting
   * <em>less</em> than it was declared to. The parse error itself is reported at the call site in
   * addition to at the declaration, since the callee's declaration might not be under compilation.
   *
   * <p>The result is cached, because dataflow calls this once per iteration per call site and
   * parsing an expression is not cheap. Clients should not side-effect the returned value, which is
   * aliased to internal state.
   *
   * @param methodInvocationNode the call site at which the side-effecting expressions will be used
   * @return the expressions that the method side-effects, viewpoint-adapted to the given
   *     invocation; or null if the method has no valid {@code @SideEffectsOnly} annotation
   */
  public @Nullable List<JavaExpression> getSideEffectsOnlyExpressions(
      MethodInvocationNode methodInvocationNode) {
    if (sideEffectsOnlyExpressionsCache.containsKey(methodInvocationNode)) {
      return sideEffectsOnlyExpressionsCache.get(methodInvocationNode);
    }
    ExecutableElement method = methodInvocationNode.getTarget().getMethod();
    List<JavaExpression> result = computeSideEffectsOnlyExpressions(method, methodInvocationNode);
    sideEffectsOnlyExpressionsCache.put(methodInvocationNode, result);
    return result;
  }

  /**
   * Returns the expressions that the invoked constructor side-effects (specified as
   * arguments/elements of {@code @SideEffectsOnly}), viewpoint-adapted to the given object
   * creation. The result omits the object under construction, to which no expression at the call
   * site refers before the call.
   *
   * <p>Returns null, which means "the object creation might side-effect anything", if any of the
   * following holds:
   *
   * <ul>
   *   <li>The invoked constructor has no {@code @SideEffectsOnly} annotation.
   *   <li>An expression of the annotation cannot be parsed or cannot be represented at the call
   *       site. For example, {@code this.f} cannot be represented, though its value might be an
   *       object that existed before the call. This method also treats {@code Outer.this} as an
   *       expression that cannot be represented.
   *   <li>The object creation creates an anonymous class that has an instance initializer. The
   *       constructor's annotation does not describe the side effects of the instance initializer.
   * </ul>
   *
   * <p>The result is cached. Clients should not side-effect the returned value, which is aliased to
   * internal state.
   *
   * @param objectCreationNode an object creation
   * @return the expressions that the object creation side-effects, or null if it might side-effect
   *     anything
   */
  public @Nullable List<JavaExpression> getSideEffectsOnlyExpressions(
      ObjectCreationNode objectCreationNode) {
    if (sideEffectsOnlyExpressionsCache.containsKey(objectCreationNode)) {
      return sideEffectsOnlyExpressionsCache.get(objectCreationNode);
    }
    List<JavaExpression> result = computeSideEffectsOnlyExpressions(objectCreationNode.getTree());
    sideEffectsOnlyExpressionsCache.put(objectCreationNode, result);
    return result;
  }

  /**
   * Computes the value that {@link #getSideEffectsOnlyExpressions(ObjectCreationNode)} caches and
   * returns; see that method for the specification.
   *
   * @param newClassTree an object creation
   * @return the expressions that the object creation side-effects, or null if it might side-effect
   *     anything
   */
  private @Nullable List<JavaExpression> computeSideEffectsOnlyExpressions(
      NewClassTree newClassTree) {
    ExecutableElement constructor = TreeUtils.getSuperConstructor(newClassTree);
    // A constructor overrides nothing, so it does not inherit a `@SideEffectsOnly` annotation.
    AnnotationMirror seOnlyAnno =
        atypeFactory.getDeclAnnotation(constructor, SideEffectsOnly.class);
    if (seOnlyAnno == null || TreeUtils.hasInstanceInitializer(newClassTree.getClassBody())) {
      return null;
    }

    List<JavaExpression> result = new ArrayList<>();
    for (String seOnlyExpr : atypeFactory.getSideEffectsOnlyExpressions(seOnlyAnno)) {
      JavaExpression atDeclaration;
      try {
        atDeclaration =
            JavaExpression.superToThisExceptCallReceivers(
                parseSideEffectsOnlyExpression(seOnlyExpr, constructor));
      } catch (JavaExpressionParseException ex) {
        // Report at the call site because the constructor's declaration might not be under
        // compilation.
        checker.reportOnce(
            newClassTree, BaseTypeVisitor.sideEffectsOnlyParseError(ex, constructor, seOnlyExpr));
        return null;
      }
      // `Outer.this` is also represented as a `ThisReference`, but it is not under construction.
      if (atDeclaration instanceof ThisReference
          && Objects.equals(
              constructor.getEnclosingElement(),
              TypesUtils.getTypeElement(atDeclaration.getType()))) {
        continue;
      }
      if (atDeclaration.containsOfClass(ThisReference.class)
          || atDeclaration.containsOfClass(SuperReference.class)) {
        return null;
      }
      JavaExpression atCallSite = atDeclaration.atConstructorInvocation(newClassTree);
      if (atCallSite.containsUnknown()) {
        return null;
      }
      result.add(JavaExpression.superToThis(atCallSite));
    }
    return result;
  }

  /**
   * Parses one expression of a {@code @SideEffectsOnly} annotation, in the scope of the method that
   * declares the annotation. The result is memoized in {@link #seOnlyParseCache}, because the parse
   * is the same for every call site of {@code declaringMethod}.
   *
   * @param expression an expression of a {@code @SideEffectsOnly} annotation
   * @param declaringMethod the method on whose declaration the annotation appears
   * @return {@code expression}, parsed in the scope of {@code declaringMethod}
   * @throws JavaExpressionParseException if {@code expression} cannot be parsed
   */
  private JavaExpression parseSideEffectsOnlyExpression(
      String expression, ExecutableElement declaringMethod) throws JavaExpressionParseException {
    CompilationUnitTree root = checker.getPathToCompilationUnit().getCompilationUnit();
    @SuppressWarnings("interning:not.interned") // checking for identity, for caching
    boolean differentTree = seOnlyParseCacheRoot != root;
    if (differentTree) {
      seOnlyParseCache.clear();
      seOnlyParseCacheRoot = root;
    }
    SeOnlyParseCacheKey key = new SeOnlyParseCacheKey(declaringMethod, expression);
    JavaExpression result = seOnlyParseCache.get(key);
    if (result == null) {
      result = StringToJavaExpression.atMethodDecl(expression, declaringMethod, checker);
      seOnlyParseCache.put(key, result);
    }
    return result;
  }

  /**
   * One expression of a {@code @SideEffectsOnly} annotation, viewpoint-adapted to a call site.
   *
   * @param declaringMethod the method on whose declaration the annotation appears
   * @param declExpr the expression as written in the annotation
   * @param callExpr the expression, viewpoint-adapted to the call site
   */
  private record SideEffectsOnlyExpression(
      ExecutableElement declaringMethod, String declExpr, JavaExpression callExpr) {}

  /**
   * Computes the value that {@link #getSideEffectsOnlyExpressions(MethodInvocationNode)} caches and
   * returns; see that method for the specification.
   *
   * @param method a method
   * @param methodInvocationNode the call site at which the side-effecting expressions will be used
   * @return the expressions that the method side-effects, viewpoint-adapted to the given
   *     invocation, or null
   */
  private @Nullable List<JavaExpression> computeSideEffectsOnlyExpressions(
      ExecutableElement method, MethodInvocationNode methodInvocationNode) {
    Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
        atypeFactory.getSideEffectsOnlyExpressionMap(method);
    if (seOnlyExpressionStrings == null) {
      return null;
    }

    List<JavaExpression> seOnlyExpressions = new ArrayList<>();

    // For deciding whether to issue a warning about viewpoint adaptation: an expression that can
    // be represented at the call site, and one that cannot.  Each records the method that declares
    // it, because `method` may inherit `@SideEffectsOnly` from more than one supertype method, in
    // which case the two expressions may come from different annotations.
    SideEffectsOnlyExpression representable = null;
    SideEffectsOnlyExpression unrepresentable = null;

    for (Map.Entry<ExecutableElement, List<String>> entry : seOnlyExpressionStrings.entrySet()) {
      // The method whose `@SideEffectsOnly` annotation contains the expressions.  It is `method`
      // itself, unless `method` inherits the annotation.
      ExecutableElement declaringMethod = entry.getKey();
      for (String seOnlyExpr : entry.getValue()) {
        try {
          // An expression is parsed in the scope of the method that declares it, which is not
          // necessarily the scope of `method`:  a field that the declaring method's class declares
          // might be shadowed or inaccessible in `method`'s class.
          // Do not use `StringToJavaExpression.atMethodInvocation(seOnlyExpr,
          // methodInvocationNode, checker)`, which obtains the invoked method from
          // `methodInvocationNode.getTree()`; that tree is null for a call that corresponds to no
          // AST tree, such as the `Iterator.next()` that an enhanced for loop is desugared to.
          // Viewpoint adaptation replaces the callee's `this` but not its `super`, so first
          // rewrite a field access such as `super.f` in terms of `this`.
          JavaExpression atDeclaration =
              JavaExpression.superToThisExceptCallReceivers(
                  parseSideEffectsOnlyExpression(seOnlyExpr, declaringMethod));
          JavaExpression exprJe;
          if (atDeclaration.containsOfClass(SuperReference.class)) {
            // The expression contains a call such as `super.m()`, which invokes the callee's
            // superclass's `m` directly.  No expression at the call site denotes its result.
            exprJe =
                new Unknown(
                    atDeclaration.getType(), "an unknown value (it calls a method on super)");
          } else {
            exprJe = atDeclaration.atMethodInvocation(methodInvocationNode);
          }

          if (exprJe.containsUnknown()) {
            unrepresentable = new SideEffectsOnlyExpression(declaringMethod, seOnlyExpr, exprJe);
          } else {
            // At a call of the form `super.m()`, viewpoint-adapting the callee's `this` yields
            // `super`.
            // The caller refers to that same object as `this`, so rewrite it that way; otherwise
            // the refinements of `this` and of its fields would not be discarded.  Every call on
            // it dispatches virtually, just as a call on the callee's `this` does, so rewriting it
            // as `this` is correct even for a method call.
            // The rewriting also turns a call such as `super.get()` that the caller writes in the
            // receiver or in an argument into `this.get()`, which conflates the two calls.  That
            // over-approximates the side effects, and `CFAbstractStore.isSideEffected` conflates
            // them in the stored expressions likewise, so a stored `super.get().f` is matched.
            exprJe = JavaExpression.superToThis(exprJe);
            seOnlyExpressions.add(exprJe);
            representable = new SideEffectsOnlyExpression(declaringMethod, seOnlyExpr, exprJe);
          }
        } catch (JavaExpressionParseException ex) {
          // Report at the call site in addition to at the callee's declaration (see
          // `BaseTypeVisitor.checkSideEffectsOnlyAnnotation`).  The callee may be declared in a
          // different compilation unit that is not currently being compiled, in which case the
          // declaration is never checked.
          // Report at the leaf of the call's tree path rather than at
          // `methodInvocationNode.getTree()`, which may be null and which is an artificial tree
          // (where errors cannot be suppressed).
          checker.reportOnce(
              methodInvocationNode.getTreePath(),
              BaseTypeVisitor.sideEffectsOnlyParseError(ex, declaringMethod, seOnlyExpr));
          return null;
        }
      }
    }

    // Nothing in the store can match an `Unknown`, so returning the expression would discard
    // no refinement at all.  Returning null makes the caller discard every refinement.
    if (representable != null
        && unrepresentable != null
        && checker.hasOption("checkPurityAnnotations")) {
      checker.reportOnce(
          methodInvocationNode.getTreePath(),
          new DiagMessage(
              Diagnostic.Kind.MANDATORY_WARNING,
              "purity.viewpoint.adaptation",
              representable.declExpr(),
              representable.callExpr(),
              ElementUtils.getSimpleDescription(representable.declaringMethod()),
              unrepresentable.declExpr(),
              ElementUtils.getSimpleDescription(unrepresentable.declaringMethod()),
              unrepresentable.callExpr()));
    }
    if (unrepresentable != null) {
      return null;
    }

    return seOnlyExpressions;
  }

  /**
   * Returns a list of initial abstract values for the fields.
   *
   * @return a list of initial abstract values for the fields
   */
  public List<FieldInitialValue<V>> getFieldInitialValues() {
    return fieldValues;
  }

  /**
   * Returns the transfer function to be used by the analysis.
   *
   * @return the transfer function to be used by the analysis
   */
  public T createTransferFunction() {
    return atypeFactory.createFlowTransferFunction(this);
  }

  /**
   * Returns an empty store of the appropriate type.
   *
   * @return an empty store of the appropriate type
   */
  public abstract S createEmptyStore(boolean sequentialSemantics);

  /**
   * Returns an identical copy of the store {@code s}.
   *
   * @return an identical copy of the store {@code s}
   */
  public abstract S createCopiedStore(S s);

  /**
   * Creates an abstract value from the annotated type mirror. The value contains the set of primary
   * annotations on the type, unless the type is an AnnotatedWildcardType. For an
   * AnnotatedWildcardType, the annotations in the created value are the primary annotations on the
   * extends bound. See {@link CFAbstractValue} for an explanation.
   *
   * @param type the type to convert into an abstract value
   * @return an abstract value containing the given annotated {@code type} or null if {@code type}
   *     is missing annotations
   */
  public @Nullable V createAbstractValue(AnnotatedTypeMirror type) {
    AnnotationMirrorSet annos;
    if (type.getKind() == TypeKind.WILDCARD) {
      annos = ((AnnotatedWildcardType) type).getExtendsBound().getPrimaryAnnotations();
    } else if (TypesUtils.isCapturedTypeVariable(type.getUnderlyingType())) {
      annos = ((AnnotatedTypeVariable) type).getUpperBound().getPrimaryAnnotations();
    } else {
      annos = type.getPrimaryAnnotations();
    }
    return createAbstractValue(annos, type.getUnderlyingType());
  }

  /**
   * Returns an abstract value containing the given {@code annotations} and {@code underlyingType}.
   * Returns null if the annotation set has missing annotations.
   *
   * @param annotations the annotations for the result annotated type
   * @param underlyingType the unannotated type for the result annotated type
   * @return an abstract value containing the given {@code annotations} and {@code underlyingType}
   *     or null if {@code annotations} is missing annotations
   */
  public abstract @Nullable V createAbstractValue(
      AnnotationMirrorSet annotations, TypeMirror underlyingType);

  // This cannot be inlined into `createAbstractValue()`, because the Java type system forbids it.
  /**
   * Default implementation for {@link #createAbstractValue(AnnotationMirrorSet, TypeMirror)}.
   *
   * @param analysis the analysis
   * @param annotations the annotations for the result annotated type
   * @param underlyingType the unannotated type for the result annotated type
   * @return an abstract value containing the given {@code annotations} and {@code underlyingType}
   */
  public final @Nullable CFValue getCfValue(
      CFAbstractAnalysis<CFValue, ?, ?> analysis,
      AnnotationMirrorSet annotations,
      TypeMirror underlyingType) {
    if (!CFAbstractValue.hasAnnotationFromEveryHierarchy(
        annotations, underlyingType, atypeFactory)) {
      return null;
    }
    return new CFValue(analysis, annotations, underlyingType);
  }

  /**
   * Returns the type hierarchy.
   *
   * @return the type hierarchy
   */
  public TypeHierarchy getTypeHierarchy() {
    return typeHierarchy;
  }

  public GenericAnnotatedTypeFactory<V, S, T, ? extends CFAbstractAnalysis<V, S, T>>
      getTypeFactory() {
    return atypeFactory;
  }

  @Override
  protected TransferResult<V, S> callTransferFunction(Node node, TransferInput<V, S> input) {
    TransferResult<V, S> result;
    try {
      assert transferFunction != null : "@AssumeAssertion(nullness): invariant";
      // A node of a switch guard might change the result of a method call in the switch selector
      // expression, which the store does not reflect.
      TransferInput<V, S> clearedInput =
          transferFunction.clearStaleSelectorValuesBefore(node, input);
      @SuppressWarnings("interning:not.interned") // checking whether a new input was created
      boolean cleared = clearedInput != input;
      // The store for an exceptional successor that the transfer function supplies no store for.
      // It is computed before the transfer function runs, because the transfer function may
      // side-effect the stores of its input.
      S clearedExceptionalStore = null;
      ExceptionBlock exceptionBlock = null;
      if (cleared
          && node.getBlock() instanceof ExceptionBlock block
          && !block.getExceptionalSuccessors().isEmpty()) {
        exceptionBlock = block;
        clearedExceptionalStore = clearedInput.copy().getRegularStore();
        // A constructor that might change one alias of the switch selector expression makes the
        // refinements of the other aliases stale, even if it throws an exception.
        transferFunction.unrefineSwitchSelectorAliasesForException(node, clearedExceptionalStore);
      }
      result = super.callTransferFunction(node, clearedInput);
      if (exceptionBlock != null && clearedExceptionalStore != null) {
        result = withExceptionalStores(result, exceptionBlock, clearedExceptionalStore);
      }
    } catch (Throwable t) {
      throw new BugInCF(node.getTree(), t);
    }
    return result;
  }

  /**
   * Returns {@code result}, with {@code defaultStore} as the store for each exceptional successor
   * of {@code block} for which {@code result} has no store.
   *
   * <p>{@link ForwardAnalysisImpl} propagates the store before a node to an exceptional successor
   * for which the transfer result has no store. When {@link #callTransferFunction} clears stale
   * values of the switch selector expression before a node of a guard, that store is the store
   * before the clearing, which still contains the stale values. If the node throws an exception,
   * its side effect might already have occurred, so the exceptional successor must receive the
   * cleared store instead. The cleared store does not contain the facts that the node establishes
   * when it completes normally.
   *
   * <p>If the node is a method call, {@code result} already has a store for each exceptional
   * successor, unless an override of {@link CFAbstractTransfer#visitMethodInvocation} discards the
   * stores that {@link CFAbstractTransfer#visitMethodInvocation} supplies, which reflect the side
   * effects of the call.
   *
   * @param result the result of the transfer function for the node of {@code block}
   * @param block the exception block whose node the transfer function analyzed
   * @param defaultStore the store before the node, with the stale selector values cleared
   * @return {@code result}, with a store for each exceptional successor of {@code block}
   */
  private TransferResult<V, S> withExceptionalStores(
      TransferResult<V, S> result, ExceptionBlock block, S defaultStore) {
    Map<TypeMirror, S> exceptionalStores = new LinkedHashMap<>();
    for (TypeMirror cause : block.getExceptionalSuccessors().keySet()) {
      S exceptionalStore = result.getExceptionalStore(cause);
      exceptionalStores.put(
          cause, exceptionalStore != null ? exceptionalStore : defaultStore.copy());
    }
    return result.withExceptionalStores(exceptionalStores);
  }

  /**
   * Returns an abstract value containing an annotated type with the annotation {@code anno}, and
   * 'top' for all other hierarchies. The underlying type is {@code underlyingType}.
   *
   * @param anno the annotation for the result annotated type
   * @param underlyingType the unannotated type for the result annotated type
   * @return an abstract value with {@code anno} and {@code underlyingType}
   */
  public V createSingleAnnotationValue(AnnotationMirror anno, TypeMirror underlyingType) {
    QualifierHierarchy hierarchy = getTypeFactory().getQualifierHierarchy();
    AnnotationMirrorSet annos = new AnnotationMirrorSet();
    annos.addAll(hierarchy.getTopAnnotations());
    AnnotationMirror f = hierarchy.findAnnotationInSameHierarchy(annos, anno);
    annos.remove(f);
    annos.add(anno);
    return createAbstractValue(annos, underlyingType);
  }

  /**
   * Returns the types utility.
   *
   * @return {@link #types}
   */
  public Types getTypes() {
    return types;
  }

  /**
   * Returns the processing environment.
   *
   * @return {@link #env}
   */
  public ProcessingEnvironment getEnv() {
    return env;
  }

  /**
   * Returns true if the given expressions might evaluate to the same object, judging by their
   * types. See {@link TypesUtils#canAlias} for details, including the cases in which the answer is
   * not conservative.
   *
   * <p>{@link CFAbstractStore#canAlias} and {@link CFAbstractStore#canAliasConservatively} call
   * this method, and so does code that has no store. A checker that changes the aliasing judgment
   * overrides this method, not {@link CFAbstractStore#canAlias}. If the override returns false
   * where this implementation returns true, then the checker must also override {@link
   * CFAbstractStore#canAliasConservatively}, which otherwise can return true even though this
   * method returns false. {@link CFAbstractStore#canAliasConservatively} determines which
   * refinements an assignment to a field or array element discards.
   *
   * @param a an expression
   * @param b another expression
   * @return true if {@code a} and {@code b} might evaluate to the same object
   */
  public boolean canAlias(JavaExpression a, JavaExpression b) {
    return TypesUtils.canAlias(a.getType(), b.getType(), types);
  }
}
