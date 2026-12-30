package org.checkerframework.framework.flow;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.UnaryTree;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import org.checkerframework.checker.nullness.qual.EnsuresNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.basetype.BaseTypeVisitor;
import org.checkerframework.dataflow.analysis.ForwardAnalysisImpl;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.ControlFlowGraph;
import org.checkerframework.dataflow.cfg.block.Block;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.Unknown;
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
   * Cache for {@link #getSideEffectsOnlyExpressions}, which would otherwise re-parse the
   * annotation's expressions once per dataflow iteration per call site. A key that is mapped to
   * null stands for the null result, so test membership with {@link Map#containsKey} rather than
   * comparing the result of {@link Map#get} to null.
   *
   * <p>{@link #initFields} clears this. As for {@link #nodesWithValueOfCache}, this can still hold
   * nodes of more than one control flow graph.
   *
   * <p>This is an {@link IdentityHashMap} because the cached values are viewpoint-adapted to a
   * particular call site, but {@link MethodInvocationNode#equals} compares only the target and the
   * arguments. Two call sites that are equal in that sense need not adapt to the same expressions,
   * so a hash map keyed by {@code equals} could return one call site's expressions for another. The
   * same node object is passed on every dataflow iteration, so identity keys still hit.
   */
  private final IdentityHashMap<MethodInvocationNode, @Nullable List<JavaExpression>>
      sideEffectsOnlyExpressionsCache = new IdentityHashMap<>();

  /**
   * The expressions in the values of {@link #sideEffectsOnlyExpressionsCache} that are field
   * accesses or array accesses but that a {@code @SideEffectsOnly} annotation lists as an object
   * rather than as a location, such as {@code holder.box} that viewpoint adaptation yields for
   * {@code #1} at a call {@code m(holder.box)}. See {@link #designatesSideEffectedObject}.
   *
   * <p>This is an identity set, because the same expression might be listed as a location at
   * another call site, as {@code holder.box} is at a call {@code holder.m()} to a method that is
   * annotated as {@code @SideEffectsOnly("this.box")}. {@link #initFields} clears this along with
   * {@link #sideEffectsOnlyExpressionsCache}.
   */
  private final Set<JavaExpression> sideEffectedObjectAccesses =
      Collections.newSetFromMap(new IdentityHashMap<>());

  /**
   * Cache for {@link CFAbstractTransfer#nodesWithValueOf}, whose result depends only on its
   * argument and on the trees around the argument's tree, but which would otherwise be recomputed
   * once per dataflow iteration per comparison.
   *
   * <p>{@link #initFields} clears this, so that it does not retain the nodes of every control flow
   * graph that was analyzed. It can still hold nodes of more than one control flow graph: a query
   * to an {@link org.checkerframework.dataflow.analysis.AnalysisResult} for a graph that was
   * analyzed earlier replays a block of that graph (see {@link #runAnalysisFor}) without calling
   * {@link #initFields}, and so adds that graph's nodes. Identity keys prevent a node of one graph
   * from matching an entry for a node of another graph. This is an {@link IdentityHashMap} because
   * the result depends on the trees around the node, but {@link Node#equals} can be true for nodes
   * that represent different trees.
   *
   * <p>When the graph belongs to a compilation unit other than the one being analyzed, the trees
   * around the node cannot be found, so {@link CFAbstractTransfer#nodesWithValueOf} assumes that
   * the enclosing comparison might write every location, including every local variable. Such a
   * result is less precise than the one computed when the graph's compilation unit is being
   * analyzed, so {@link #clearRootDependentCachesIfRootChanged} discards this cache when the
   * compilation unit that is being analyzed changes.
   */
  final IdentityHashMap<Node, CFAbstractTransfer.NodesWithValueOfResult> nodesWithValueOfCache =
      new IdentityHashMap<>();

  /**
   * Cache for {@code CFAbstractTransfer.abstractValueMayChangeBeforeComparison}, whose result, like
   * that of {@link CFAbstractTransfer#nodesWithValueOf}, depends only on its argument and on the
   * trees around the argument's tree. {@link #initFields} clears this; see {@link
   * #nodesWithValueOfCache} for why it can still hold nodes of more than one control flow graph,
   * why it is an {@link IdentityHashMap}, and why {@link #clearRootDependentCachesIfRootChanged}
   * also clears it.
   */
  final IdentityHashMap<Node, Boolean> abstractValueMayChangeBeforeComparisonCache =
      new IdentityHashMap<>();

  /**
   * The compilation unit that was being analyzed when the entries of {@link #nodesWithValueOfCache}
   * and {@link #abstractValueMayChangeBeforeComparisonCache} were computed; null if they are empty.
   */
  private @Nullable CompilationUnitTree rootDependentCachesRoot;

  /**
   * Cache for {@code CFAbstractTransfer.localVariableAssignments}, which {@code
   * CFAbstractTransfer.postfixTreeOfTemporary} would otherwise compute by scanning a block once per
   * temporary variable that the block uses. {@link #initFields} clears this; see {@link
   * #nodesWithValueOfCache} for why it can still hold blocks of more than one control flow graph.
   */
  final IdentityHashMap<Block, Map<String, @Nullable UnaryTree>> localVariableAssignmentsCache =
      new IdentityHashMap<>();

  /**
   * Cache for {@link StringToJavaExpression#atMethodDecl}, as called by {@link
   * #computeSideEffectsOnlyExpressions}. Parsing an expression in the scope of the method that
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
    super.performAnalysis(cfg);
  }

  @Override
  @EnsuresNonNull("this.cfg")
  protected void initFields(ControlFlowGraph cfg) {
    // The caches' keys are nodes of the control flow graph that was analyzed previously.  Clear
    // them here rather than in `performAnalysis(cfg, fieldValues)`, so that the inherited
    // `performAnalysis(cfg)` clears them too.
    sideEffectsOnlyExpressionsCache.clear();
    sideEffectedObjectAccesses.clear();
    nodesWithValueOfCache.clear();
    abstractValueMayChangeBeforeComparisonCache.clear();
    localVariableAssignmentsCache.clear();
    rootDependentCachesRoot = null;
    super.initFields(cfg);
  }

  /**
   * Clears {@link #nodesWithValueOfCache} and {@link #abstractValueMayChangeBeforeComparisonCache}
   * if the compilation unit that is being analyzed is not the one for which their entries were
   * computed. Their entries depend on whether the trees around a node are in the compilation unit
   * that is being analyzed. Call this before reading or writing either cache.
   */
  void clearRootDependentCachesIfRootChanged() {
    CompilationUnitTree root = checker.getPathToCompilationUnit().getCompilationUnit();
    @SuppressWarnings("interning:not.interned") // checking for identity, for caching
    boolean differentTree = rootDependentCachesRoot != root;
    if (differentTree) {
      nodesWithValueOfCache.clear();
      abstractValueMayChangeBeforeComparisonCache.clear();
      rootDependentCachesRoot = root;
    }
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
   * <p>The result omits an expression that the call cannot side-effect: one that the annotation
   * lists as a value rather than as a location, such as {@code #1}, if the call passes a primitive,
   * an immutable object such as a {@code String}, or a class literal for it. For example, the
   * result is empty for a call {@code touch(holder.name)} to a method that is annotated as
   * {@code @SideEffectsOnly("#1")}, if {@code name} is a {@code String}.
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
    List<JavaExpression> result =
        computeSideEffectsOnlyExpressions(
            method, je -> je.atMethodInvocation(methodInvocationNode), methodInvocationNode);
    sideEffectsOnlyExpressionsCache.put(methodInvocationNode, result);
    return result;
  }

  /**
   * Returns the expressions that a call {@code receiver.method()} side-effects, for a method that
   * has no formal parameters. This is like {@link
   * #getSideEffectsOnlyExpressions(MethodInvocationNode)}, but for an implicit call for which the
   * caller has no node, such as a call to a record component accessor that matching a record
   * pattern performs. Unlike that method, this method issues no diagnostics and does not cache its
   * result.
   *
   * @param method a method that has no formal parameters
   * @param receiver the receiver of the call; an {@link Unknown} if it is not known
   * @return the expressions that the call side-effects, viewpoint-adapted to {@code receiver}; or
   *     null if {@code method} has no valid {@code @SideEffectsOnly} annotation, or if the
   *     annotation contains an expression that cannot be represented at the call, as when it
   *     mentions {@code this} and {@code receiver} is an {@link Unknown}
   */
  /*package-private*/ @Nullable List<JavaExpression> getSideEffectsOnlyExpressions(
      ExecutableElement method, JavaExpression receiver) {
    return computeSideEffectsOnlyExpressions(method, je -> je.atFieldAccess(receiver), null);
  }

  /**
   * Returns true if the given expression, which is an element of a result of {@link
   * #getSideEffectsOnlyExpressions}, designates an object that the call might modify, rather than a
   * field or array element that the call might reassign. An expression designates a location if it
   * is a field access or an array access, unless it is the viewpoint adaptation of an expression
   * that is neither, as {@code holder.box} is for {@code #1} at a call {@code m(holder.box)}.
   *
   * <p>A call might modify every object that is reached through an expression that it side-effects,
   * whether that expression designates an object or a location, including through other references
   * to such an object. But only a call that side-effects a location might reassign that location. A
   * call that side-effects an object, such as {@code m(holder.box)} for {@code #1}, does not
   * reassign the location that holds the object, such as {@code holder.box}, unless it reaches that
   * location through the object.
   *
   * @param seOnlyExpr an element of a result of {@link #getSideEffectsOnlyExpressions}
   * @return true if {@code seOnlyExpr} designates an object rather than a location
   */
  public boolean designatesSideEffectedObject(JavaExpression seOnlyExpr) {
    return !(seOnlyExpr instanceof FieldAccess || seOnlyExpr instanceof ArrayAccess)
        || sideEffectedObjectAccesses.contains(seOnlyExpr);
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
   * returns, and that {@link #getSideEffectsOnlyExpressions(ExecutableElement, JavaExpression)}
   * returns; see those methods for the specification.
   *
   * @param method a method
   * @param atCall viewpoint-adapts an expression in the scope of {@code method} to a call of {@code
   *     method}
   * @param methodInvocationNode the call, or null if it has no node; used for diagnostics. If it is
   *     null, this method issues no diagnostics.
   * @return the expressions that {@code method} side-effects, viewpoint-adapted to the call, or
   *     null
   */
  private @Nullable List<JavaExpression> computeSideEffectsOnlyExpressions(
      ExecutableElement method,
      UnaryOperator<JavaExpression> atCall,
      @Nullable MethodInvocationNode methodInvocationNode) {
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
            exprJe = atCall.apply(atDeclaration);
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
            representable = new SideEffectsOnlyExpression(declaringMethod, seOnlyExpr, exprJe);
            if (exprJe instanceof ClassName && !(atDeclaration instanceof ClassName)) {
              // The annotation lists an object, such as `#1`, and the call passes a class literal,
              // such as `Box.class`, for it.  The call receives a `Class` object, which it cannot
              // modify; that does not permit it to write the static fields of `Box`, as an
              // annotation that names the class itself does.
              continue;
            }
            boolean listsLocation =
                atDeclaration instanceof FieldAccess || atDeclaration instanceof ArrayAccess;
            if (!listsLocation
                && !(exprJe instanceof ClassName)
                && CFAbstractTransfer.isImmutableWithSubtypes(exprJe.getType())) {
              // The annotation lists a value, such as `#1`, and the call passes a primitive or an
              // immutable object, such as the String `holder.name`, for it.  The call cannot modify
              // that value, and it does not reassign the location that holds it.
              continue;
            }
            if ((exprJe instanceof FieldAccess || exprJe instanceof ArrayAccess)
                && !listsLocation) {
              // The annotation lists an object, such as `#1` or `this`, that the call passes as a
              // field or an array element, such as `holder.box`.  The call might modify that
              // object, but it does not reassign the location that holds it.
              sideEffectedObjectAccesses.add(exprJe);
            }
            seOnlyExpressions.add(exprJe);
          }
        } catch (JavaExpressionParseException ex) {
          // Report at the call site in addition to at the callee's declaration (see
          // `BaseTypeVisitor.checkSideEffectsOnlyAnnotation`).  The callee may be declared in a
          // different compilation unit that is not currently being compiled, in which case the
          // declaration is never checked.
          // Report at the leaf of the call's tree path rather than at
          // `methodInvocationNode.getTree()`, which may be null and which is an artificial tree
          // (where errors cannot be suppressed).
          if (methodInvocationNode != null) {
            checker.reportOnce(
                methodInvocationNode.getTreePath(),
                BaseTypeVisitor.sideEffectsOnlyParseError(ex, declaringMethod, seOnlyExpr));
          }
          return null;
        }
      }
    }

    // Nothing in the store can match an `Unknown`, so returning the expression would discard
    // no refinement at all.  Returning null makes the caller discard every refinement.
    if (representable != null
        && unrepresentable != null
        && methodInvocationNode != null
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
      result = super.callTransferFunction(node, input);
    } catch (Throwable t) {
      throw new BugInCF(node.getTree(), t);
    }
    return result;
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
