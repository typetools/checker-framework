package org.checkerframework.dataflow.cfg.builder;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.AssertTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BindingPatternTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.BreakTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ContinueTree;
import com.sun.source.tree.DoWhileLoopTree;
import com.sun.source.tree.EmptyStatementTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ErroneousTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.LabeledStatementTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.SynchronizedTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.UnionTypeTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.WhileLoopTree;
import com.sun.source.tree.WildcardTree;
import com.sun.source.tree.YieldTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import com.sun.tools.javac.code.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.Name;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.ReferenceType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.UnionType;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.Store.FlowRule;
import org.checkerframework.dataflow.cfg.UnderlyingAST;
import org.checkerframework.dataflow.cfg.node.AddSuppressedMarkerNode;
import org.checkerframework.dataflow.cfg.node.AnyPatternNode;
import org.checkerframework.dataflow.cfg.node.ArrayAccessNode;
import org.checkerframework.dataflow.cfg.node.ArrayCreationNode;
import org.checkerframework.dataflow.cfg.node.ArrayTypeNode;
import org.checkerframework.dataflow.cfg.node.AssertionErrorNode;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.BitwiseAndNode;
import org.checkerframework.dataflow.cfg.node.BitwiseComplementNode;
import org.checkerframework.dataflow.cfg.node.BitwiseOrNode;
import org.checkerframework.dataflow.cfg.node.BitwiseXorNode;
import org.checkerframework.dataflow.cfg.node.BooleanLiteralNode;
import org.checkerframework.dataflow.cfg.node.CaseNode;
import org.checkerframework.dataflow.cfg.node.CatchMarkerNode;
import org.checkerframework.dataflow.cfg.node.CharacterLiteralNode;
import org.checkerframework.dataflow.cfg.node.ClassDeclarationNode;
import org.checkerframework.dataflow.cfg.node.ClassNameNode;
import org.checkerframework.dataflow.cfg.node.ConditionalAndNode;
import org.checkerframework.dataflow.cfg.node.ConditionalNotNode;
import org.checkerframework.dataflow.cfg.node.ConditionalOrNode;
import org.checkerframework.dataflow.cfg.node.DeconstructorPatternNode;
import org.checkerframework.dataflow.cfg.node.DoubleLiteralNode;
import org.checkerframework.dataflow.cfg.node.EqualToNode;
import org.checkerframework.dataflow.cfg.node.ExplicitThisNode;
import org.checkerframework.dataflow.cfg.node.ExpressionStatementNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.FloatLiteralNode;
import org.checkerframework.dataflow.cfg.node.FloatingDivisionNode;
import org.checkerframework.dataflow.cfg.node.FloatingRemainderNode;
import org.checkerframework.dataflow.cfg.node.FunctionalInterfaceNode;
import org.checkerframework.dataflow.cfg.node.GreaterThanNode;
import org.checkerframework.dataflow.cfg.node.GreaterThanOrEqualNode;
import org.checkerframework.dataflow.cfg.node.ImplicitThisNode;
import org.checkerframework.dataflow.cfg.node.InstanceOfNode;
import org.checkerframework.dataflow.cfg.node.IntegerDivisionNode;
import org.checkerframework.dataflow.cfg.node.IntegerLiteralNode;
import org.checkerframework.dataflow.cfg.node.IntegerRemainderNode;
import org.checkerframework.dataflow.cfg.node.LambdaResultExpressionNode;
import org.checkerframework.dataflow.cfg.node.LeftShiftNode;
import org.checkerframework.dataflow.cfg.node.LessThanNode;
import org.checkerframework.dataflow.cfg.node.LessThanOrEqualNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.LongLiteralNode;
import org.checkerframework.dataflow.cfg.node.MarkerNode;
import org.checkerframework.dataflow.cfg.node.MethodAccessNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode.BoxingConversion;
import org.checkerframework.dataflow.cfg.node.NarrowingConversionNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NotEqualNode;
import org.checkerframework.dataflow.cfg.node.NullChkNode;
import org.checkerframework.dataflow.cfg.node.NullLiteralNode;
import org.checkerframework.dataflow.cfg.node.NumericalAdditionNode;
import org.checkerframework.dataflow.cfg.node.NumericalMinusNode;
import org.checkerframework.dataflow.cfg.node.NumericalMultiplicationNode;
import org.checkerframework.dataflow.cfg.node.NumericalPlusNode;
import org.checkerframework.dataflow.cfg.node.NumericalSubtractionNode;
import org.checkerframework.dataflow.cfg.node.ObjectCreationNode;
import org.checkerframework.dataflow.cfg.node.PackageNameNode;
import org.checkerframework.dataflow.cfg.node.ParameterizedTypeNode;
import org.checkerframework.dataflow.cfg.node.PrimitiveTypeNode;
import org.checkerframework.dataflow.cfg.node.ReturnNode;
import org.checkerframework.dataflow.cfg.node.SignedRightShiftNode;
import org.checkerframework.dataflow.cfg.node.StringConcatenateNode;
import org.checkerframework.dataflow.cfg.node.StringConversionNode;
import org.checkerframework.dataflow.cfg.node.StringLiteralNode;
import org.checkerframework.dataflow.cfg.node.SuperNode;
import org.checkerframework.dataflow.cfg.node.SwitchExpressionNode;
import org.checkerframework.dataflow.cfg.node.SynchronizedNode;
import org.checkerframework.dataflow.cfg.node.TernaryExpressionNode;
import org.checkerframework.dataflow.cfg.node.ThisNode;
import org.checkerframework.dataflow.cfg.node.ThrowNode;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
import org.checkerframework.dataflow.cfg.node.UnsignedRightShiftNode;
import org.checkerframework.dataflow.cfg.node.VariableDeclarationNode;
import org.checkerframework.dataflow.cfg.node.WideningConversionNode;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.qual.AssertMethod;
import org.checkerframework.dataflow.qual.TerminatesExecution;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.SystemUtil;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TreeUtils.MemberReferenceKind;
import org.checkerframework.javacutil.TreeUtilsAfterJava17.CaseUtils;
import org.checkerframework.javacutil.TreeUtilsAfterJava17.DeconstructionPatternUtils;
import org.checkerframework.javacutil.TypeAnnotationUtils;
import org.checkerframework.javacutil.TypeKindUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.checkerframework.javacutil.trees.TreeBuilder;
import org.plumelib.util.ArrayMap;
import org.plumelib.util.ArraySet;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.IdentityArraySet;

/**
 * Class that performs phase one of the translation process. It generates the following information:
 *
 * <ul>
 *   <li>A sequence of extended nodes.
 *   <li>A set of bindings from {@link Label}s to positions in the node sequence.
 *   <li>A set of leader nodes that give rise to basic blocks in phase two.
 *   <li>A mapping from AST tree nodes to {@link Node}s.
 * </ul>
 *
 * <p>The return type of this scanner is {@link Node}. For expressions, the corresponding node is
 * returned to allow linking between different nodes.
 *
 * <p>However, for statements there is usually no single {@link Node} that is created, and thus null
 * is returned.
 *
 * <p>Every {@code visit*} method is assumed to add at least one extended node to the list of nodes
 * (which might only be a jump).
 *
 * <p>The entry point to process a single body (e.g., method, lambda, top-level block) is {@link
 * #process(TreePath, UnderlyingAST)}.
 */
@SuppressWarnings("nullness") // TODO
public class CFGTranslationPhaseOne extends TreeScanner<Node, Void> {

  /** Path to the tree currently being scanned. */
  private TreePath path;

  /** Annotation processing environment and its associated type and tree utilities. */
  protected final ProcessingEnvironment env;

  /** The javac element utilities. */
  protected final Elements elements;

  /** The javac type utilities. */
  protected final Types types;

  /** The javac tree utilities. */
  protected final Trees trees;

  /** The tree builder. */
  protected final TreeBuilder treeBuilder;

  /** The annotation provider, e.g., a type factory. */
  protected final AnnotationProvider annotationProvider;

  /** True if assertions can be assumed to be disabled. */
  protected final boolean assumeAssertionsDisabled;

  /** True if assertions can be assumed to be enabled. */
  protected final boolean assumeAssertionsEnabled;

  /* --------------------------------------------------------- */
  /* Extended Node Types and Labels */
  /* --------------------------------------------------------- */

  /** Special label to identify the regular exit. */
  private final Label regularExitLabel;

  /** Special label to identify the exceptional exit. */
  private final Label exceptionalExitLabel;

  /**
   * Current {@link LabelCell} to which a return statement should jump, or null if there is no valid
   * destination.
   */
  private @Nullable LabelCell returnTargetLC;

  /**
   * Current {@link LabelCell} to which a break statement with no label should jump, or null if
   * there is no valid destination.
   */
  private @Nullable LabelCell breakTargetLC;

  /**
   * The current {@link LabelCell} to which a yield statement should jump, or null if there is no
   * valid destination, as outside any switch expression. This differs from {@link #breakTargetLC}
   * wherever a yield statement and an unlabeled break statement leave different constructs: within
   * a loop or a switch statement that is nested in a switch expression, and within a try statement
   * that has a finally block (or resources), where each of the two gets its own fresh {@link
   * LabelCell}.
   */
  private @Nullable LabelCell yieldTargetLC;

  /**
   * Map from AST label Names to CFG {@link Label}s for breaks. Each labeled statement creates two
   * CFG {@link Label}s, one for break and one for continue.
   */
  private Map<Name, Label> breakLabels;

  /**
   * Current {@link LabelCell} to which a continue statement with no label should jump, or null if
   * there is no valid destination.
   */
  private @Nullable LabelCell continueTargetLC;

  /**
   * Map from AST label Names to CFG {@link Label}s for continues. Each labeled statement creates
   * two CFG {@link Label}s, one for break and one for continue.
   */
  private Map<Name, Label> continueLabels;

  /** Nested scopes of try-catch blocks in force at the current program point. */
  private final TryStack tryStack;

  /** SwitchBuilder for the current switch. Used to match yield statements to enclosing switches. */
  private SwitchBuilder switchBuilder;

  /**
   * The method invocations whose receiver might be null, so that the invocation might throw a
   * {@code NullPointerException} after it evaluates its arguments. {@link #visitMethodInvocation}
   * adds an invocation before it translates the invocation's arguments, and {@link
   * #treatMethodAsAssert} reads this set.
   */
  private final Set<MethodInvocationTree> invocationsWithNullableReceiver =
      Collections.newSetFromMap(new IdentityHashMap<>());

  /** The switch expressions none of whose results may be null. */
  private final Set<SwitchExpressionNode> neverNullSwitchExpressions =
      Collections.newSetFromMap(new IdentityHashMap<>());

  /**
   * The threshold on the number of nodes in extra exceptional copies of finally blocks. Once the
   * extra copies contain this many nodes, new exception types that reach a finally block share one
   * exceptional copy of that finally block. This is not a strict maximum: the count is checked
   * before each copy is made, so a copy begun below the threshold can take the count above it.
   *
   * <p>An exceptional copy of a finally block is a translation of the finally block that runs when
   * an exception reaches the finally block, and that rethrows the exception after the finally block
   * completes normally. An extra copy is one other than the first exceptional copy of a given
   * finally block. See {@link #handleFinally}.
   */
  private static final int EXTRA_EXCEPTIONAL_FINALLY_NODES_BUDGET = 10_000;

  /**
   * The maximum number of sets of types that one search for a common subclass examines. See {@link
   * #mayHaveCommonSubclass(List, List, Set)}.
   */
  private static final int COMMON_SUBCLASS_SEARCH_BUDGET = 1_000;

  /**
   * The number of nodes in extra exceptional copies of finally blocks so far. A node is counted
   * once for each extra copy that contains it, so a node in an extra copy that is nested within
   * another extra copy is counted more than once.
   */
  private int extraExceptionalFinallyNodes = 0;

  /**
   * Maps from AST {@link Tree}s to sets of {@link Node}s. Every Tree that produces a value will
   * have at least one corresponding Node. Trees that undergo implicit conversions, such as boxing
   * or unboxing, can map to two distinct Nodes. The Node for the value before implicit conversion
   * is stored in the treeToCfgNodes, while the Node for the value after implicit conversion is
   * stored in the treeToImplicitlyConvertedCfgNodes.
   */
  private final IdentityHashMap<Tree, Set<Node>> treeToCfgNodes;

  /**
   * Map from AST {@link Tree}s to sets of {@link Node}s for their values after implicit conversion.
   */
  private final IdentityHashMap<Tree, Set<Node>> treeToImplicitlyConvertedCfgNodes;

  /**
   * Map from postfix increment or decrement trees that are AST {@link UnaryTree}s to the synthetic
   * tree that is {@code v + 1} or {@code v - 1}.
   */
  private final IdentityHashMap<UnaryTree, BinaryTree> postfixTreeToCfgNodes;

  /** The list of extended nodes. */
  private final ArrayList<ExtendedNode> nodeList;

  /** The bindings of labels to positions (i.e., indices) in the {@code nodeList}. */
  private final Map<Label, Integer> bindings;

  /** The set of leaders (represented as indices into {@code nodeList}). */
  private final Set<Integer> leaders;

  /**
   * All return nodes (if any) encountered. Only includes return statements that actually return
   * something.
   */
  private final List<ReturnNode> returnNodes;

  /**
   * Class declarations that have been encountered when building the control-flow graph for a
   * method. It is a set because the CFG builder translates a finally block more than once, so it
   * encounters a class declaration in a finally block more than once.
   */
  private final Set<ClassTree> declaredClasses;

  /**
   * Lambdas encountered when building the control-flow graph for a method, variable initializer, or
   * initializer. It is a set because the CFG builder translates a finally block more than once, so
   * it encounters a lambda in a finally block more than once.
   */
  private final Set<LambdaExpressionTree> declaredLambdas;

  /** The ArithmeticException type. */
  protected final TypeMirror arithmeticExceptionType;

  /** The ArrayIndexOutOfBoundsException type. */
  protected final TypeMirror arrayIndexOutOfBoundsExceptionType;

  /** The AssertionError type. */
  protected final TypeMirror assertionErrorType;

  /** The ClassCastException type. */
  protected final TypeMirror classCastExceptionType;

  /** The Error type. */
  protected final TypeMirror errorType;

  /** The IllegalArgumentException type. */
  protected final TypeMirror illegalArgumentExceptionType;

  /** The Iterable type (erased). */
  protected final TypeMirror iterableType;

  /** The NegativeArraySizeException type. */
  protected final TypeMirror negativeArraySizeExceptionType;

  /** The NullPointerException type. */
  protected final TypeMirror nullPointerExceptionType;

  /** The OutOfMemoryError type. */
  protected final @Nullable TypeMirror outOfMemoryErrorType;

  /** The ClassCircularityError type. */
  protected final @Nullable TypeMirror classCircularityErrorType;

  /** The ClassFormatError type. */
  protected final @Nullable TypeMirror classFormatErrorType;

  /** The NoClassDefFoundError type. */
  protected final @Nullable TypeMirror noClassDefFoundErrorType;

  /** The String type. */
  protected final TypeMirror stringType;

  /** The Throwable type. */
  protected final TypeMirror throwableType;

  /**
   * Supertypes of all unchecked exceptions. The size is 2 and the contents are {@code
   * RuntimeException} and {@code Error}.
   */
  protected final Set<TypeMirror> uncheckedExceptionTypes;

  /**
   * Exceptions that can be thrown by array creation "new SomeType[]". The size is 2 and the
   * contents are {@code NegativeArraySizeException} and {@code OutOfMemoryError}. This list comes
   * from JLS 15.10.1 "Run-Time Evaluation of Array Creation Expressions".
   */
  protected final Set<TypeMirror> newArrayExceptionTypes;

  /**
   * Exceptions that can be thrown by array access "a[i]". The size is 2 and the contents are {@code
   * ArrayIndexOutOfBoundsException} and {@code NullPointerException}.
   */
  protected final Set<TypeMirror> arrayAccessExceptionTypes;

  /**
   * Creates a {@link CFGTranslationPhaseOne}.
   *
   * @param treeBuilder builder for new AST nodes
   * @param annotationProvider extracts annotations from AST nodes
   * @param assumeAssertionsDisabled true if assertions can be assumed to be disabled
   * @param assumeAssertionsEnabled true if assertions can be assumed to be enabled
   * @param env annotation processing environment containing type utilities
   */
  @SuppressWarnings("this-escape")
  public CFGTranslationPhaseOne(
      TreeBuilder treeBuilder,
      AnnotationProvider annotationProvider,
      boolean assumeAssertionsEnabled,
      boolean assumeAssertionsDisabled,
      ProcessingEnvironment env) {
    this.env = env;
    this.treeBuilder = treeBuilder;
    this.annotationProvider = annotationProvider;

    assert !(assumeAssertionsDisabled && assumeAssertionsEnabled);
    this.assumeAssertionsEnabled = assumeAssertionsEnabled;
    this.assumeAssertionsDisabled = assumeAssertionsDisabled;

    elements = env.getElementUtils();
    types = env.getTypeUtils();
    trees = Trees.instance(env);

    // initialize lists and maps
    treeToCfgNodes = new IdentityHashMap<>();
    treeToImplicitlyConvertedCfgNodes = new IdentityHashMap<>();
    postfixTreeToCfgNodes = new IdentityHashMap<>();
    nodeList = new ArrayList<>();
    bindings = new HashMap<>();
    leaders = new HashSet<>();

    regularExitLabel = new Label();
    exceptionalExitLabel = new Label();
    tryStack = new TryStack(exceptionalExitLabel);
    returnTargetLC = new LabelCell(regularExitLabel);
    breakLabels = new HashMap<>(4);
    continueLabels = new HashMap<>(4);
    returnNodes = new ArrayList<>();
    declaredClasses = new LinkedHashSet<>();
    declaredLambdas = new LinkedHashSet<>();

    arithmeticExceptionType = getTypeMirror(ArithmeticException.class);
    arrayIndexOutOfBoundsExceptionType = getTypeMirror(ArrayIndexOutOfBoundsException.class);
    assertionErrorType = getTypeMirror(AssertionError.class);
    classCastExceptionType = getTypeMirror(ClassCastException.class);
    errorType = getTypeMirror(Error.class);
    illegalArgumentExceptionType = getTypeMirror(IllegalArgumentException.class);
    iterableType = types.erasure(getTypeMirror(Iterable.class));
    negativeArraySizeExceptionType = getTypeMirror(NegativeArraySizeException.class);
    nullPointerExceptionType = getTypeMirror(NullPointerException.class);
    outOfMemoryErrorType = maybeGetTypeMirror(OutOfMemoryError.class);
    classCircularityErrorType = maybeGetTypeMirror(ClassCircularityError.class);
    classFormatErrorType = maybeGetTypeMirror(ClassFormatError.class);
    noClassDefFoundErrorType = maybeGetTypeMirror(NoClassDefFoundError.class);
    stringType = getTypeMirror(String.class);
    throwableType = getTypeMirror(Throwable.class);

    uncheckedExceptionTypes = new ArraySet<>(2);
    uncheckedExceptionTypes.add(getTypeMirror(RuntimeException.class));
    uncheckedExceptionTypes.add(errorType);
    newArrayExceptionTypes = new ArraySet<>(2);
    newArrayExceptionTypes.add(negativeArraySizeExceptionType);
    if (outOfMemoryErrorType != null) {
      newArrayExceptionTypes.add(outOfMemoryErrorType);
    }
    arrayAccessExceptionTypes = new ArraySet<>(2);
    arrayAccessExceptionTypes.add(arrayIndexOutOfBoundsExceptionType);
    arrayAccessExceptionTypes.add(nullPointerExceptionType);
  }

  /**
   * Performs the actual work of phase one: processing a single body (of a method, lambda, top-level
   * block, etc.).
   *
   * @param bodyPath path to the body of the underlying AST's method
   * @param underlyingAST the AST for which the CFG is to be built
   * @return the result of phase one
   */
  public PhaseOneResult process(TreePath bodyPath, UnderlyingAST underlyingAST) {

    // Set class variables
    this.path = bodyPath;

    // Traverse AST of the method body.
    try { // "finally" clause is "this.path = null"
      Node finalNode = scan(path.getLeaf(), null);

      // If we are building the CFG for a lambda with a single expression as the body, then
      // add an extra node for the result of that lambda.
      if (underlyingAST.getKind() == UnderlyingAST.Kind.LAMBDA) {
        LambdaExpressionTree lambdaTree = ((UnderlyingAST.CFGLambda) underlyingAST).getLambdaTree();
        if (lambdaTree.getBodyKind() == LambdaExpressionTree.BodyKind.EXPRESSION) {
          Node resultNode =
              new LambdaResultExpressionNode((ExpressionTree) lambdaTree.getBody(), finalNode);
          extendWithNode(resultNode);
        }
      }

      // Add marker to indicate that the next block will be the exit block.
      // Note: if there is a return statement earlier in the method (which is always the case
      // for non-void methods), then this is not strictly necessary. However, it is also not a
      // problem, as it will just generate a degenerate control graph case that will be
      // removed in a later phase.
      nodeList.add(new UnconditionalJump(regularExitLabel));

      return new PhaseOneResult(
          underlyingAST,
          treeToCfgNodes,
          treeToImplicitlyConvertedCfgNodes,
          postfixTreeToCfgNodes,
          nodeList,
          bindings,
          leaders,
          returnNodes,
          regularExitLabel,
          exceptionalExitLabel,
          new ArrayList<>(declaredClasses),
          new ArrayList<>(declaredLambdas),
          types);
    } finally {
      this.path = null;
    }
  }

  /**
   * Processes a single body within {@code root}. This method does not process the entire given
   * CompilationUnitTree. Rather, it processes one body (of a method/lambda/etc.) within it, which
   * corresponds to {@code underlyingAST}.
   *
   * @param root the compilation unit
   * @param underlyingAST the AST corresponding to the body to process
   * @return a PhaseOneResult
   */
  public PhaseOneResult process(CompilationUnitTree root, UnderlyingAST underlyingAST) {
    // TODO: Isn't this costly? Is there no cache we can reuse?
    TreePath bodyPath = trees.getPath(root, underlyingAST.getCode());
    assert bodyPath != null;
    return process(bodyPath, underlyingAST);
  }

  /**
   * Performs any actions required when CFG translation creates a new Tree that is not part of the
   * original AST.
   *
   * @param tree the newly created Tree
   */
  public void handleArtificialTree(Tree tree) {}

  /**
   * Returns the current path for the tree currently being scanned.
   *
   * @return the current path
   */
  public TreePath getCurrentPath() {
    return path;
  }

  @Override
  public Node scan(Tree tree, Void p) {
    if (tree == null) {
      return null;
    }

    TreePath prev = path;
    @SuppressWarnings("interning:not.interned") // Looking for exact match.
    boolean treeIsLeaf = path.getLeaf() != tree;
    if (treeIsLeaf) {
      path = new TreePath(path, tree);
    }
    try {
      // TODO: use JCP to add version-specific behavior
      if (SystemUtil.jreVersion >= 21) {
        // For features added after JDK 17, use String comparison to support compiling on JDK 17.
        switch (tree.getKind().name()) {
          case "DECONSTRUCTION_PATTERN" -> {
            return visitDeconstructionPattern21(tree, p);
          }
          case "ANY_PATTERN" -> {
            return visitAnyPattern22(tree, p);
          }
          default -> {
            // fall through to generic behavior
          }
        }
      }

      return tree.accept(this, p);
    } finally {
      path = prev;
    }
  }

  /* --------------------------------------------------------- */
  /* Nodes and Labels Management */
  /* --------------------------------------------------------- */

  /**
   * Adds a node to the lookup map if it is not already present.
   *
   * @param node the node to add to the lookup map
   */
  protected void addToLookupMap(Node node) {
    Tree tree = node.getTree();
    if (tree == null) {
      return;
    }
    Set<Node> existing = treeToCfgNodes.get(tree);
    if (existing == null) {
      Set<Node> newSet = new IdentityArraySet<>(1);
      newSet.add(node);
      treeToCfgNodes.put(tree, newSet);
    } else {
      existing.add(node);
    }

    Tree enclosingParens = parenMapping.get(tree);
    while (enclosingParens != null) {
      Set<Node> exp =
          treeToCfgNodes.computeIfAbsent(enclosingParens, k -> new IdentityArraySet<>(1));
      exp.add(node);
      enclosingParens = parenMapping.get(enclosingParens);
    }
  }

  /**
   * Adds a node to the lookup map for implicitly converted values. The node should refer to a Tree
   * and that Tree should already be in the lookup map for values before implicit conversion. This
   * method is used to update the Tree-Node mapping with implicit conversion nodes.
   *
   * @param node the node to add to the lookup map
   */
  protected void addToImplicitlyConvertedLookupMap(Node node) {
    Tree tree = node.getTree();
    addToImplicitlyConvertedLookupMap(tree, node);
  }

  /**
   * Adds a node to the lookup map for implicitly converted values. The tree argument should already
   * be in the lookup map for values before implicit conversion. This method is used to update the
   * Tree-Node mapping with implicit conversion nodes.
   *
   * @param tree the tree used as a key in the map
   * @param node the node to add to the lookup map
   */
  protected void addToImplicitlyConvertedLookupMap(Tree tree, Node node) {
    assert tree != null;
    assert treeToCfgNodes.containsKey(tree);
    Set<Node> existing = treeToImplicitlyConvertedCfgNodes.get(tree);
    if (existing == null) {
      Set<Node> newSet = new IdentityArraySet<>(1);
      newSet.add(node);
      treeToImplicitlyConvertedCfgNodes.put(tree, newSet);
    } else {
      existing.add(node);
    }
  }

  /**
   * Extends the list of extended nodes with a node.
   *
   * @param node the node to add
   */
  protected void extendWithNode(Node node) {
    addToLookupMap(node);
    extendWithExtendedNode(new NodeHolder(node));
  }

  /**
   * Extend the list of extended nodes with a node that might throw a {@code NullPointerException}.
   *
   * @param node the node to add
   * @param mayThrowNullPointerException true if the node might throw a {@code NullPointerException}
   */
  private void extendWithNode(Node node, boolean mayThrowNullPointerException) {
    if (mayThrowNullPointerException) {
      extendWithNodeWithException(node, nullPointerExceptionType);
    } else {
      extendWithNode(node);
    }
  }

  /**
   * Extends the list of extended nodes with a node, where {@code node} might throw the exception
   * {@code cause}.
   *
   * @param node the node to add
   * @param cause an exception that the node might throw
   * @return the node holder
   */
  protected NodeWithExceptionsHolder extendWithNodeWithException(Node node, TypeMirror cause) {
    addToLookupMap(node);
    return extendWithNodeWithExceptions(node, Collections.singleton(cause));
  }

  /**
   * Extends the list of extended nodes with a node, where {@code node} might throw any of the
   * exceptions in {@code causes}.
   *
   * @param node the node to add
   * @param causes the set of exceptions that the node might throw
   * @return the node holder
   */
  protected NodeWithExceptionsHolder extendWithNodeWithExceptions(
      Node node, Set<? extends TypeMirror> causes) {
    addToLookupMap(node);
    Map<TypeMirror, Set<Label>> exceptions = new ArrayMap<>(causes.size());
    for (TypeMirror cause : causes) {
      exceptions.put(cause, tryStack.possibleLabels(cause));
    }
    NodeWithExceptionsHolder exNode = new NodeWithExceptionsHolder(node, exceptions);
    extendWithExtendedNode(exNode);
    return exNode;
  }

  /**
   * Extends the list of extended nodes with a ClassName node.
   *
   * <p>Evaluating a class literal kicks off class loading (JLS 15.8.2), which can fail and throw
   * one of the specified subclasses of a LinkageError or an OutOfMemoryError (JLS 12.2.1).
   *
   * @param node the ClassName node to add
   * @return the node holder
   */
  protected NodeWithExceptionsHolder extendWithClassNameNode(ClassNameNode node) {
    Set<TypeMirror> thrownSet = new ArraySet<>(4);
    if (classCircularityErrorType != null) {
      thrownSet.add(classCircularityErrorType);
    }
    if (classFormatErrorType != null) {
      thrownSet.add(classFormatErrorType);
    }
    if (noClassDefFoundErrorType != null) {
      thrownSet.add(noClassDefFoundErrorType);
    }
    if (outOfMemoryErrorType != null) {
      thrownSet.add(outOfMemoryErrorType);
    }

    return extendWithNodeWithExceptions(node, thrownSet);
  }

  /**
   * Inserts {@code node} after {@code pred} in the list of extended nodes, or appends to the list
   * if {@code pred} is not present.
   *
   * @param <T> the type of the node
   * @param node the node to add
   * @param pred the desired predecessor of node
   * @return {@code node}
   */
  protected <T extends Node> T insertNodeAfter(T node, Node pred) {
    addToLookupMap(node);
    insertExtendedNodeAfter(new NodeHolder(node), pred);
    return node;
  }

  /**
   * Inserts a {@code node} that might throw the exceptions in {@code causes} after {@code pred} in
   * the list of extended nodes, or appends to the list if {@code pred} is not present.
   *
   * @param node the node to add
   * @param causes the set of exceptions that the node might throw
   * @param pred the desired predecessor of node
   * @return the node holder
   */
  protected NodeWithExceptionsHolder insertNodeWithExceptionsAfter(
      Node node, Set<TypeMirror> causes, Node pred) {
    addToLookupMap(node);
    Map<TypeMirror, Set<Label>> exceptions = new ArrayMap<>(causes.size());
    for (TypeMirror cause : causes) {
      exceptions.put(cause, tryStack.possibleLabels(cause));
    }
    NodeWithExceptionsHolder exNode = new NodeWithExceptionsHolder(node, exceptions);
    insertExtendedNodeAfter(exNode, pred);
    return exNode;
  }

  /**
   * Extends the list of extended nodes with an extended node.
   *
   * @param n the extended node
   */
  protected void extendWithExtendedNode(ExtendedNode n) {
    nodeList.add(n);
  }

  /**
   * Inserts {@code n} after the node {@code pred} in the list of extended nodes, or appends {@code
   * n} if {@code pred} is not present.
   *
   * @param n the extended node
   * @param pred the desired predecessor
   */
  @SuppressWarnings("ModifyCollectionInEnhancedForLoop")
  protected void insertExtendedNodeAfter(ExtendedNode n, @FindDistinct Node pred) {
    // Search backward from the end because `pred` is almost always the node most recently
    // appended or inserted (e.g. the chained conversions in box()/unbox()/widen()/narrow()), so
    // it is at or near the tail of `nodeList`.
    int index = -1;
    for (int i = nodeList.size() - 1; i >= 0; i--) {
      ExtendedNode inList = nodeList.get(i);
      if (inList instanceof NodeHolder || inList instanceof NodeWithExceptionsHolder) {
        if (inList.getNode() == pred) {
          index = i;
          break;
        }
      }
    }
    if (index != -1 && index == nodeList.size() - 1) {
      // `pred` is the last node, so `n` is appended.  Avoid scanning all bindings and leaders:
      // only a label bound to the next node, whose index is `nodeList.size()`, must move past
      // `n`.  Every bound index is a leader (see addLabelForNextNode), so if `nodeList.size()` is
      // not a leader, then no label is bound to it.
      int insertionIndex = nodeList.size();
      nodeList.add(n);
      if (leaders.remove(insertionIndex)) {
        leaders.add(insertionIndex + 1);
        for (Map.Entry<Label, Integer> e : bindings.entrySet()) {
          if (e.getValue() == insertionIndex) {
            e.setValue(insertionIndex + 1);
          }
        }
      }
    } else if (index != -1) {
      nodeList.add(index + 1, n);
      // update bindings
      for (Map.Entry<Label, Integer> e : bindings.entrySet()) {
        if (e.getValue() >= index + 1) {
          bindings.put(e.getKey(), e.getValue() + 1);
        }
      }
      // update leaders
      Set<Integer> oldLeaders = new HashSet<>(leaders);
      leaders.clear();
      for (Integer l : oldLeaders) {
        if (l >= index + 1) {
          leaders.add(l + 1);
        } else {
          leaders.add(l);
        }
      }
    } else {
      nodeList.add(n);
    }
  }

  /**
   * Adds the label {@code l} to the extended node that will be placed next in the sequence.
   *
   * @param l the label to add to the forthcoming extended node
   */
  protected void addLabelForNextNode(Label l) {
    if (bindings.containsKey(l)) {
      throw new BugInCF("bindings already contains key %s: %s", l, bindings);
    }
    leaders.add(nodeList.size());
    bindings.put(l, nodeList.size());
  }

  /* --------------------------------------------------------- */
  /* Utility Methods */
  /* --------------------------------------------------------- */

  /**
   * The UID for the next unique name.
   *
   * <p>This is static so that names are unique across all CFGs, not just within one CFG. Therefore,
   * a client can use the name of a temporary variable to identify it, even in a data structure that
   * holds the temporary variables of more than one method.
   */
  protected static final AtomicLong uid = new AtomicLong();

  /**
   * Returns a unique name starting with {@code prefix}.
   *
   * @param prefix the prefix of the unique name
   * @return a unique name starting with {@code prefix}
   */
  protected String uniqueName(String prefix) {
    return prefix + "#num" + uid.getAndIncrement();
  }

  /**
   * If the input node is an unboxed primitive type, inserts a call to the appropriate valueOf
   * method; otherwise, leaves it alone.
   *
   * @param node an input node
   * @return a Node representing the boxed version of the input, which might simply be the input
   *     node
   */
  protected Node box(Node node) {
    // For boxing conversion, see JLS 5.1.7
    if (TypesUtils.isPrimitive(node.getType())) {
      PrimitiveType primitive = types.getPrimitiveType(node.getType().getKind());
      TypeMirror boxedType = types.getDeclaredType(types.boxedClass(primitive));

      TypeElement boxedElement = (TypeElement) ((DeclaredType) boxedType).asElement();
      IdentifierTree classTree = treeBuilder.buildClassUse(boxedElement);
      handleArtificialTree(classTree);
      // No need to handle possible errors from evaluating a class literal here
      // since this is synthetic code that can't fail.
      ClassNameNode className = new ClassNameNode(classTree);
      className.setInSource(false);
      insertNodeAfter(className, node);

      MemberSelectTree valueOfSelect = treeBuilder.buildValueOfMethodAccess(classTree);
      handleArtificialTree(valueOfSelect);
      MethodAccessNode valueOfAccess = new MethodAccessNode(valueOfSelect, className);
      valueOfAccess.setInSource(false);
      insertNodeAfter(valueOfAccess, className);

      MethodInvocationTree valueOfCall =
          treeBuilder.buildMethodInvocation(valueOfSelect, (ExpressionTree) node.getTree());
      handleArtificialTree(valueOfCall);
      Node boxed =
          new MethodInvocationNode(
              valueOfCall,
              valueOfAccess,
              Collections.singletonList(node),
              getCurrentPath(),
              BoxingConversion.BOXING);
      boxed.setInSource(false);
      // Add Throwable to account for unchecked exceptions
      addToImplicitlyConvertedLookupMap(node.getTree(), boxed);
      insertNodeWithExceptionsAfter(boxed, uncheckedExceptionTypes, valueOfAccess);
      return boxed;
    } else {
      return node;
    }
  }

  /**
   * Returns the unboxed version of {@code node}, if unboxing conversion applies to its type (see
   * {@link TypesUtils#boxedPrimitiveForUnboxing}); otherwise returns {@code node}. To unbox {@code
   * node}, this method inserts a call to a method such as {@code intValue()}, which throws a
   * NullPointerException if {@code node} is null.
   *
   * @param node an input node
   * @return a Node representing the unboxed version of the input, which might simply be the input
   *     node
   */
  protected Node unbox(Node node) {
    if (TypesUtils.isUnboxable(node.getType(), types)) {

      MemberSelectTree primValueSelect = treeBuilder.buildPrimValueMethodAccess(node.getTree());
      handleArtificialTree(primValueSelect);
      MethodAccessNode primValueAccess = new MethodAccessNode(primValueSelect, node);
      primValueAccess.setInSource(false);
      if (mayBeNull(node)) {
        insertNodeWithExceptionsAfter(
            primValueAccess, Collections.singleton(nullPointerExceptionType), node);
      } else {
        insertNodeAfter(primValueAccess, node);
      }

      MethodInvocationTree primValueCall = treeBuilder.buildMethodInvocation(primValueSelect);
      handleArtificialTree(primValueCall);
      Node unboxed =
          new MethodInvocationNode(
              primValueCall,
              primValueAccess,
              Collections.emptyList(),
              getCurrentPath(),
              BoxingConversion.UNBOXING);
      unboxed.setInSource(false);

      // Add Throwable to account for unchecked exceptions
      addToImplicitlyConvertedLookupMap(node.getTree(), unboxed);
      insertNodeWithExceptionsAfter(unboxed, uncheckedExceptionTypes, primValueAccess);
      return unboxed;
    } else {
      return node;
    }
  }

  /**
   * Returns information about the tree's type for deciding which operand conversions to apply.
   * Records whether unboxing conversion applies and whether the type is numeric or boolean after
   * unboxing. The recorded type is the unboxed type if unboxing applies, or the original type
   * otherwise.
   *
   * @param tree a tree whose type to inspect
   * @return information about the tree's type and its unboxing conversion
   */
  private TreeInfo getTreeInfo(Tree tree) {
    TypeMirror type = TreeUtils.typeOf(tree);
    boolean isUnboxable = TypesUtils.isUnboxable(type, types);
    TypeMirror unboxedType = TypesUtils.unboxedTypeOrSelf(type, types);

    boolean isBoolean = TypesUtils.isBooleanType(unboxedType);
    boolean isNumeric = TypesUtils.isNumericPrimitive(unboxedType);

    return new TreeInfo() {
      @Override
      public boolean isNumericAfterUnboxing() {
        return isNumeric;
      }

      @Override
      public boolean isUnboxable() {
        return isUnboxable;
      }

      @Override
      public boolean isBooleanAfterUnboxing() {
        return isBoolean;
      }

      @Override
      public TypeMirror unboxedType() {
        return unboxedType;
      }
    };
  }

  /**
   * Returns the unboxed tree if necessary, as described in JLS 5.1.8.
   *
   * @return the unboxed tree if necessary, as described in JLS 5.1.8
   */
  private Node unboxAsNeeded(Node node, boolean boxed) {
    return boxed ? unbox(node) : node;
  }

  /**
   * Converts the input node to String type, if it isn't already.
   *
   * @param node an input node
   * @return a Node with the value promoted to String, which might be the input node
   */
  protected Node stringConversion(Node node) {
    // For string conversion, see JLS 5.1.11
    if (!TypesUtils.isString(node.getType())) {
      Node converted = new StringConversionNode(node.getTree(), node, stringType);
      addToImplicitlyConvertedLookupMap(converted);
      TypeMirror type = node.getType();
      if (type.getKind().isPrimitive()
          || type.getKind() == TypeKind.NULL
          || TypesUtils.isUnboxable(type, types)) {
        insertNodeAfter(converted, node);
      } else {
        // The conversion invokes the operand's toString() method, which might throw.
        insertNodeWithExceptionsAfter(converted, uncheckedExceptionTypes, node);
      }
      return converted;
    } else {
      return node;
    }
  }

  /**
   * Performs unary numeric promotion on the input node.
   *
   * @param node a node producing a value of numeric primitive type, or of a type that unboxing
   *     conversion converts to one (see {@link TypesUtils#boxedPrimitiveForUnboxing})
   * @return a Node with the value promoted to int, long, float, or double; might be the input node
   */
  protected Node unaryNumericPromotion(Node node) {
    // For unary numeric promotion, see JLS 5.6.1
    node = unbox(node);

    switch (node.getType().getKind()) {
      case BYTE, CHAR, SHORT -> {
        TypeMirror intType = types.getPrimitiveType(TypeKind.INT);
        Node widened = new WideningConversionNode(node.getTree(), node, intType);
        addToImplicitlyConvertedLookupMap(widened);
        insertNodeAfter(widened, node);
        return widened;
      }
      default -> {
        // Nothing to do.
      }
    }

    return node;
  }

  /**
   * Computes the type to which two numeric types must be promoted before performing a binary
   * numeric operation on them. The input types must both be convertible to numeric primitive types,
   * and the output type is primitive.
   *
   * @param left the type of the left operand
   * @param right the type of the right operand
   * @return a TypeMirror representing the binary numeric promoted type
   */
  protected TypeMirror binaryPromotedType(TypeMirror left, TypeMirror right) {
    left = TypesUtils.unboxedTypeOrSelf(left, types);
    right = TypesUtils.unboxedTypeOrSelf(right, types);

    TypeKind promotedTypeKind = TypeKindUtils.widenedNumericType(left, right);
    return types.getPrimitiveType(promotedTypeKind);
  }

  /**
   * Performs binary numeric promotion on the input node to make it match the expression type.
   *
   * @param node a node producing a value of numeric primitive type, or of a type that unboxing
   *     conversion converts to one (see {@link TypesUtils#boxedPrimitiveForUnboxing})
   * @param exprType the type to promote the value to
   * @return a Node with the value promoted to the exprType, which might be the input node
   */
  protected Node binaryNumericPromotion(Node node, TypeMirror exprType) {
    // For binary numeric promotion, see JLS 5.6.2
    node = unbox(node);

    if (!types.isSameType(node.getType(), exprType)) {
      Node widened = new WideningConversionNode(node.getTree(), node, exprType);
      addToImplicitlyConvertedLookupMap(widened);
      insertNodeAfter(widened, node);
      return widened;
    } else {
      return node;
    }
  }

  /**
   * Performs widening primitive conversion on the input node to make it match the destination type.
   *
   * @param node a node producing a value of numeric primitive type
   * @param destType the type to widen the value to
   * @return a Node with the value widened to the destType, which might be the input node
   */
  protected Node widen(Node node, TypeMirror destType) {
    // For widening conversion, see JLS 5.1.2
    assert TypesUtils.isPrimitive(node.getType()) && TypesUtils.isPrimitive(destType)
        : "widening must be applied to primitive types";
    if (types.isSubtype(node.getType(), destType) && !types.isSameType(node.getType(), destType)) {
      Node widened = new WideningConversionNode(node.getTree(), node, destType);
      addToImplicitlyConvertedLookupMap(widened);
      insertNodeAfter(widened, node);
      return widened;
    } else {
      return node;
    }
  }

  /**
   * Performs narrowing conversion (JLS 5.1.3), or the widening and narrowing conversion from byte
   * to char (JLS 5.1.4), on the input node to make it match the destination type. Does nothing if
   * the conversion from the type of the node to the destination type is an identity or widening
   * conversion.
   *
   * @param node a node producing a value of numeric primitive type
   * @param destType the numeric primitive type to narrow the value to
   * @return a Node with the value narrowed to the destType, which might be the input node
   */
  protected Node narrow(Node node, TypeMirror destType) {
    assert TypesUtils.isNumericPrimitive(node.getType()) && TypesUtils.isNumericPrimitive(destType)
        : "narrowing must be applied to numeric primitive types";
    // Test `!types.isSubtype(node.getType(), destType)` (that is, "not a widening conversion"),
    // not `types.isSubtype(destType, node.getType())`:  char is neither a subtype nor a supertype
    // of byte and short, but a constant char can be narrowed to byte or short (and a constant
    // byte or short to char) by assignment conversion (JLS 5.2).  Any conversion between distinct
    // numeric primitive types that is not a widening conversion is a narrowing conversion (or,
    // for byte to char, a widening and narrowing conversion, JLS 5.1.4).
    if (!types.isSameType(destType, node.getType()) && !types.isSubtype(node.getType(), destType)) {
      // The conversion from the type of node to destType is a narrowing conversion (or, for byte
      // to char, a widening and narrowing conversion).
      Node narrowed = new NarrowingConversionNode(node.getTree(), node, destType);
      addToImplicitlyConvertedLookupMap(narrowed);
      insertNodeAfter(narrowed, node);
      return narrowed;
    } else {
      return node;
    }
  }

  /**
   * Performs narrowing conversion and optionally boxing conversion on the input node to make it
   * match the destination type.
   *
   * @param node a node producing a value of numeric primitive type
   * @param destType the type to narrow the value to: a numeric primitive type, or a type that
   *     unboxing conversion converts to one (see {@link TypesUtils#boxedPrimitiveForUnboxing})
   * @return a Node with the value narrowed and boxed to the destType, which might be the input node
   */
  protected Node narrowAndBox(Node node, TypeMirror destType) {
    if (TypesUtils.isUnboxable(destType, types)) {
      return box(narrow(node, TypesUtils.unboxedTypeOrSelf(destType, types)));
    } else {
      return narrow(node, destType);
    }
  }

  /**
   * Returns true if the node is a compile-time constant of type {@code byte}, {@code short}, {@code
   * char}, or {@code int}, and varType is {@code byte}, {@code short}, or {@code char}, or a type
   * that unboxing conversion converts to one of them, such as {@code Short}. When varType is {@code
   * byte}, {@code short}, {@code char}, {@code Byte}, {@code Short}, or {@code Character}, and the
   * constant's value is representable in the primitive type of varType, assignment conversion
   * converts such a constant to the primitive type of varType, even by a narrowing conversion,
   * before boxing it if varType is a wrapper class (JLS 5.2), as in {@code byte b = 1;}, {@code
   * Byte b = 'a';}, and {@code Short s = (byte) 1;}. Java does not permit this conversion if the
   * value is not representable, as in {@code byte b = 128;}, nor to other types that unbox to one
   * of those primitive types, such as a type variable {@code T extends Short}: {@code T t = 1;} is
   * illegal. This method does not check representability.
   *
   * @param node a node whose value is being converted
   * @param varType the type of a variable (or general LHS) to be converted to
   * @return true if the node is a compile-time constant of type {@code byte}, {@code short}, {@code
   *     char}, or {@code int}, and varType is {@code byte}, {@code short}, or {@code char}, or a
   *     type that unboxing conversion converts to one of them
   */
  protected boolean isNarrowableConstantConversion(Node node, TypeMirror varType) {
    TypeKind nodeKind = node.getType().getKind();
    boolean isNodeKindNarrowable =
        nodeKind == TypeKind.BYTE
            || nodeKind == TypeKind.SHORT
            || nodeKind == TypeKind.CHAR
            || nodeKind == TypeKind.INT;
    return isNodeKindNarrowable
        && TypesUtils.canBeNarrowingPrimitiveConversion(varType, types)
        && node.getTree() instanceof ExpressionTree expressionTree
        && TreeUtils.isCompileTimeConstant(expressionTree);
  }

  /**
   * Converts the given compile-time constant to the given type, which is {@code byte}, {@code
   * short}, or {@code char}, or a type that unboxing conversion converts to one of them. The
   * conversion widens or narrows the constant to the primitive type of varType, then, if varType is
   * not primitive, boxes it to the wrapper class of that primitive type. When varType is {@code
   * byte}, {@code short}, {@code char}, {@code Byte}, {@code Short}, or {@code Character}, and the
   * constant's value is representable in the primitive type of varType, this is what assignment
   * conversion does (JLS 5.2); Java does not permit such an assignment if the value is not
   * representable, nor to any other type, such as a type variable {@code T extends Short}. For
   * example, this method boxes {@code (byte) 1} by {@code Short.valueOf()} in {@code Short s =
   * (byte) 1;}.
   *
   * @param node a node producing a compile-time constant of type {@code byte}, {@code short},
   *     {@code char}, or {@code int}
   * @param varType the type to convert the constant to: {@code byte}, {@code short}, or {@code
   *     char}, or a type that unboxing conversion converts to one of them, such as {@code Short}
   * @return a Node with the value converted to varType, which might be the input node
   * @see #isNarrowableConstantConversion
   */
  protected Node convertNarrowableConstant(Node node, TypeMirror varType) {
    TypeMirror primitiveType = TypesUtils.unboxedTypeOrSelf(varType, types);
    // If widen() changes the node, then narrowAndBox() only boxes it.
    return narrowAndBox(widen(node, primitiveType), varType);
  }

  /**
   * Assignment conversion and method invocation conversion are almost identical, except that
   * assignment conversion allows narrowing. We factor out the common logic here.
   *
   * @param node a Node producing a value
   * @param varType the type of a variable
   * @param contextAllowsNarrowing if true, allow narrowing (for assignment conversion); if false,
   *     do not (for method invocation conversion)
   * @return a Node with the value converted to the type of the variable, which might be the input
   *     node itself
   */
  protected Node commonConvert(Node node, TypeMirror varType, boolean contextAllowsNarrowing) {
    // For assignment conversion, see JLS 5.2
    // For method invocation conversion, see JLS 5.3

    // Check for identical types or "identity conversion"
    TypeMirror nodeType = node.getType();
    boolean isSameType = types.isSameType(nodeType, varType);
    if (isSameType) {
      return node;
    }

    boolean isRightNumeric = TypesUtils.isNumericPrimitive(nodeType);
    boolean isRightPrimitive = TypesUtils.isPrimitive(nodeType);
    boolean isRightUnboxable = TypesUtils.isUnboxable(nodeType, types);
    boolean isRightReference = nodeType instanceof ReferenceType;
    boolean isLeftNumeric = TypesUtils.isNumericPrimitive(varType);
    boolean isLeftPrimitive = TypesUtils.isPrimitive(varType);
    // boolean isLeftBoxed = TypesUtils.isBoxedPrimitive(varType);
    boolean isLeftReference = varType instanceof ReferenceType;
    boolean isSubtype = types.isSubtype(nodeType, varType);

    if (isRightNumeric && isLeftNumeric && isSubtype) {
      node = widen(node, varType);
    } else if (isRightReference && isLeftReference && isSubtype) {
      // widening reference conversion is a no-op, but if it
      // applies, then later conversions do not.
    } else if (isRightPrimitive && isLeftReference) {
      if (contextAllowsNarrowing && isNarrowableConstantConversion(node, varType)) {
        node = convertNarrowableConstant(node, varType);
      } else {
        node = box(node);
      }
    } else if (isRightUnboxable && isLeftPrimitive) {
      node = unbox(node);
      nodeType = node.getType();

      if (types.isSubtype(nodeType, varType) && !types.isSameType(nodeType, varType)) {
        node = widen(node, varType);
      }
    } else if (isRightPrimitive && isLeftPrimitive) {
      if (contextAllowsNarrowing && isNarrowableConstantConversion(node, varType)) {
        node = convertNarrowableConstant(node, varType);
      }
    }
    // `node` might have been re-assigned; if `nodeType` is needed, set it again.
    // nodeType = node.getType();

    // TODO: if checkers need to know about null references of
    // a particular type, add logic for them here.

    return node;
  }

  /**
   * Performs assignment conversion so that the node can be assigned to a variable of the given
   * type.
   *
   * @param node a Node producing a value
   * @param varType the type of a variable
   * @return a Node with the value converted to the type of the variable, which might be the input
   *     node itself
   */
  protected Node assignConvert(Node node, TypeMirror varType) {
    return commonConvert(node, varType, true);
  }

  /**
   * Performs method invocation conversion so that the node can be passed as a formal parameter of
   * the given type.
   *
   * @param node a Node producing a value
   * @param formalType the type of a formal parameter
   * @return a Node with the value converted to the type of the formal, which might be the input
   *     node itself
   */
  protected Node methodInvocationConvert(Node node, TypeMirror formalType) {
    return commonConvert(node, formalType, false);
  }

  /**
   * Given a method element, its type at the call site, and a list of argument expressions, returns
   * a list of {@link Node}s representing the arguments converted for a call of the method. This
   * method applies to both method invocations and constructor calls.
   *
   * <p>For {@code outer.new Inner(...) {...}}, the anonymous constructor's first parameter is the
   * enclosing instance {@code outer}, which is not among {@code actualExprs}. This method skips
   * that parameter and matches the remaining formal parameters with {@code actualExprs}; see {@link
   * TreeUtils#parametersForArguments}.
   *
   * @param tree the invocation tree for the call
   * @param method an ExecutableElement representing a method to be called
   * @param methodType an ExecutableType representing the type of the method call; the type must be
   *     viewpoint-adapted to the call. For an anonymous constructor with an explicit enclosing
   *     expression, its first parameter type is that of the enclosing instance.
   * @param actualExprs a List of argument expressions to a call
   * @return a List of {@link Node}s representing arguments after conversions required by a call to
   *     this method
   */
  protected List<Node> convertCallArguments(
      ExpressionTree tree,
      ExecutableElement method,
      ExecutableType methodType,
      List<? extends ExpressionTree> actualExprs) {
    // NOTE: It is important to convert one method argument before generating CFG nodes for the
    // next argument, since label binding expects nodes to be generated in execution order.
    // Therefore, this method first determines which conversions need to be applied and then
    // iterates over the actual arguments.
    List<? extends TypeMirror> formals =
        TreeUtils.parametersForArguments(method, tree, methodType.getParameterTypes());
    int numFormals = formals.size();

    ArrayList<Node> convertedNodes = new ArrayList<>(numFormals);
    AssertMethodTuple assertMethodTuple = getAssertMethodTuple(method);

    int numActuals = actualExprs.size();
    if (method.isVarArgs()) {
      // Create a new array argument if the actuals outnumber the formals, or if the last
      // actual is not assignable to the last formal.
      int lastArgIndex = numFormals - 1;
      TypeMirror lastParamType = formals.get(lastArgIndex);
      if (numActuals == numFormals
          && types.isAssignable(TreeUtils.typeOf(actualExprs.get(numActuals - 1)), lastParamType)) {
        // Normal call with no array creation, apply method
        // invocation conversion to all arguments.
        for (int i = 0; i < numActuals; i++) {
          Node actualVal = scan(actualExprs.get(i), null);
          if (i == assertMethodTuple.booleanParam) {
            treatMethodAsAssert((MethodInvocationTree) tree, assertMethodTuple, actualVal);
          }
          if (actualVal == null) {
            throw new BugInCF(
                "CFGBuilder: scan returned null for %s [%s]",
                actualExprs.get(i), actualExprs.get(i).getClass());
          }
          convertedNodes.add(methodInvocationConvert(actualVal, formals.get(i)));
        }
      } else {
        assert lastParamType instanceof ArrayType : "variable argument formal must be an array";
        // Apply method invocation conversion to lastArgIndex arguments and use the
        // remaining ones to initialize an array.
        for (int i = 0; i < lastArgIndex; i++) {
          Node actualVal = scan(actualExprs.get(i), null);
          if (i == assertMethodTuple.booleanParam) {
            treatMethodAsAssert((MethodInvocationTree) tree, assertMethodTuple, actualVal);
          }
          convertedNodes.add(methodInvocationConvert(actualVal, formals.get(i)));
        }

        TypeMirror elemType = ((ArrayType) lastParamType).getComponentType();

        List<ExpressionTree> inits = new ArrayList<>(numActuals - lastArgIndex);
        List<Node> initializers = new ArrayList<>(numActuals - lastArgIndex);
        for (int i = lastArgIndex; i < numActuals; i++) {
          inits.add(actualExprs.get(i));
          Node actualVal = scan(actualExprs.get(i), null);
          initializers.add(assignConvert(actualVal, elemType));
        }

        NewArrayTree wrappedVarargs = treeBuilder.buildNewArray(elemType, inits);
        handleArtificialTree(wrappedVarargs);

        Node lastArgument =
            new ArrayCreationNode(
                wrappedVarargs,
                lastParamType,
                /* dimensions= */ Collections.emptyList(),
                initializers);
        extendWithNode(lastArgument);

        convertedNodes.add(lastArgument);
      }
    } else {
      for (int i = 0; i < numActuals; i++) {
        Node actualVal = scan(actualExprs.get(i), null);
        if (i == assertMethodTuple.booleanParam) {
          treatMethodAsAssert((MethodInvocationTree) tree, assertMethodTuple, actualVal);
        }
        convertedNodes.add(methodInvocationConvert(actualVal, formals.get(i)));
      }
    }

    return convertedNodes;
  }

  /**
   * Returns the AssertMethodTuple for {@code method}. If {@code method} is not an assert method,
   * then {@link AssertMethodTuple#NONE} is returned.
   *
   * @param method a method element that might be an assert method
   * @return the AssertMethodTuple for {@code method}
   */
  protected AssertMethodTuple getAssertMethodTuple(ExecutableElement method) {
    AnnotationMirror assertMethodAnno =
        annotationProvider.getDeclAnnotation(method, AssertMethod.class);
    if (assertMethodAnno == null) {
      return AssertMethodTuple.NONE;
    }

    // Dataflow does not require checker-qual.jar to be on the users classpath, so
    // AnnotationUtils.getElementValue(...) cannot be used.

    int booleanParam =
        AnnotationUtils.getElementValueNotOnClasspath(
                assertMethodAnno, "parameter", Integer.class, 1)
            - 1;

    TypeMirror exceptionType =
        AnnotationUtils.getElementValueNotOnClasspath(
            assertMethodAnno, "value", Type.ClassType.class, (Type.ClassType) assertionErrorType);
    boolean isAssertFalse =
        AnnotationUtils.getElementValueNotOnClasspath(
            assertMethodAnno, "isAssertFalse", Boolean.class, false);
    return new AssertMethodTuple(booleanParam, exceptionType, isAssertFalse);
  }

  /**
   * Holds the elements of an {@link AssertMethod} annotation.
   *
   * @param booleanParam 0-based index of the parameter of the expression that is tested by the
   *     assert method. (Or -1 if this isn't an assert method.)
   * @param exceptionType the type of the exception thrown by the assert method
   * @param isAssertFalse true if this is an assert false method
   */
  /*package-private*/ record AssertMethodTuple(
      int booleanParam, TypeMirror exceptionType, boolean isAssertFalse) {

    /** A tuple representing the lack of an {@link AssertMethodTuple}. */
    /*package-private*/ static final AssertMethodTuple NONE =
        new AssertMethodTuple(-1, null, false);
  }

  /**
   * Converts an operand of a conditional expression to the type of the whole expression.
   *
   * @param node a node occurring as the second or third operand of a conditional expression
   * @param destType the type to promote the value to
   * @return a Node with the value promoted to the destType, which might be the input node
   */
  protected Node conditionalExprPromotion(Node node, TypeMirror destType) {
    // For rules on converting operands of conditional expressions,
    // JLS 15.25
    TypeMirror nodeType = node.getType();

    // If the operand is already the same type as the whole
    // expression, then do nothing.
    if (types.isSameType(nodeType, destType)) {
      return node;
    }

    // If the operand is a primitive and the whole expression is
    // boxed, then apply boxing.
    if (TypesUtils.isPrimitive(nodeType) && TypesUtils.isBoxedPrimitive(destType)) {
      return box(node);
    }

    boolean isNodeUnboxable = TypesUtils.isUnboxable(nodeType, types);
    TypeMirror unboxedNodeType = TypesUtils.unboxedTypeOrSelf(nodeType, types);
    // Test `destType` itself, not its unboxed type.  When the conditional expression has a
    // reference type, such as `b ? t : null` where `t` has type `T extends Integer`, no operand
    // undergoes unboxing or numeric promotion (JLS 15.25.3), even an operand whose type is
    // unboxable.
    if (TypesUtils.isNumericPrimitive(unboxedNodeType) && TypesUtils.isNumericPrimitive(destType)) {
      // If the operand is byte or Byte and the whole expression is
      // short, then convert to short.
      if (unboxedNodeType.getKind() == TypeKind.BYTE && destType.getKind() == TypeKind.SHORT) {
        if (isNodeUnboxable) {
          node = unbox(node);
        }
        return widen(node, destType);
      }

      // If the operand is Byte, Short or Character and the whole expression
      // is the unboxed version of it, then apply unboxing.
      TypeKind destKind = destType.getKind();
      if (destKind == TypeKind.BYTE || destKind == TypeKind.CHAR || destKind == TypeKind.SHORT) {
        if (isNodeUnboxable) {
          return unbox(node);
        } else if (nodeType.getKind() == TypeKind.INT) {
          return narrow(node, destType);
        }
      }

      return binaryNumericPromotion(node, destType);
    }

    // For the final case in JLS 15.25, apply boxing but not lub.
    if (TypesUtils.isPrimitive(nodeType)
        && (destType.getKind() == TypeKind.DECLARED
            || destType.getKind() == TypeKind.UNION
            || destType.getKind() == TypeKind.INTERSECTION)) {
      return box(node);
    }

    return node;
  }

  /**
   * Returns the label {@link Name} of the leaf in the argument path, or null if the leaf is not a
   * labeled statement.
   */
  protected @Nullable Name getLabel(TreePath path) {
    if (path.getParentPath() != null) {
      Tree parent = path.getParentPath().getLeaf();
      if (parent instanceof LabeledStatementTree lst) {
        return lst.getLabel();
      }
    }
    return null;
  }

  /* --------------------------------------------------------- */
  /* Visitor Methods */
  /* --------------------------------------------------------- */

  @Override
  public Node visitCompilationUnit(CompilationUnitTree tree, Void p) {
    throw new BugInCF("CompilationUnitTree is unexpected in AST to CFG translation");
  }

  @Override
  public Node visitImport(ImportTree tree, Void p) {
    throw new BugInCF("ImportTree is unexpected in AST to CFG translation: " + tree);
  }

  // This is not invoked for top-level classes.  Maybe it is, for classes defined within method
  // bodies.
  @Override
  public Node visitClass(ClassTree tree, Void p) {
    declaredClasses.add(tree);
    Node classbody = new ClassDeclarationNode(tree);
    extendWithNode(classbody);
    return classbody;
  }

  @Override
  public Node visitMethod(MethodTree tree, Void p) {
    throw new BugInCF("MethodTree is unexpected in AST to CFG translation");
  }

  @Override
  public Node visitVariable(VariableTree tree, Void p) {

    // see JLS 14.4

    boolean isField = false;
    if (getCurrentPath().getParentPath() != null) {
      Tree.Kind kind = getCurrentPath().getParentPath().getLeaf().getKind();
      if (kind == Tree.Kind.CLASS
          || kind == Tree.Kind.INTERFACE
          || kind == Tree.Kind.ENUM
          || kind == Tree.Kind.RECORD) {
        isField = true;
      }
    }
    Node node = null;

    ClassTree enclosingClass = TreePathUtil.enclosingClass(getCurrentPath());
    TypeElement classElem = TreeUtils.elementFromDeclaration(enclosingClass);
    Node receiver = new ImplicitThisNode(classElem.asType());

    if (isField) {
      ExpressionTree initializer = tree.getInitializer();
      assert initializer != null;
      node =
          translateAssignment(
              tree,
              new FieldAccessNode(tree, TreeUtils.elementFromDeclaration(tree), receiver),
              initializer);
    } else {
      // local variable definition
      VariableDeclarationNode decl = new VariableDeclarationNode(tree);
      extendWithNode(decl);

      // initializer

      ExpressionTree initializer = tree.getInitializer();
      if (initializer != null) {
        node = translateAssignment(tree, new LocalVariableNode(tree, receiver), initializer);
      }
    }

    return node;
  }

  @Override
  public Node visitEmptyStatement(EmptyStatementTree tree, Void p) {
    return null;
  }

  @Override
  public Node visitBlock(BlockTree tree, Void p) {
    for (StatementTree n : tree.getStatements()) {
      scan(n, null);
    }
    return null;
  }

  @Override
  public Node visitDoWhileLoop(DoWhileLoopTree tree, Void p) {
    Name parentLabel = getLabel(getCurrentPath());

    Label loopEntry = new Label();
    Label loopExit = new Label();

    // If the loop is a labeled statement, then its continue target is identical for continues
    // with no label and continues with the loop's label.
    Label conditionStart;
    if (parentLabel != null) {
      conditionStart = continueLabels.get(parentLabel);
    } else {
      conditionStart = new Label();
    }

    LabelCell oldBreakTargetLC = breakTargetLC;
    breakTargetLC = new LabelCell(loopExit);

    LabelCell oldContinueTargetLC = continueTargetLC;
    continueTargetLC = new LabelCell(conditionStart);

    // Loop body
    addLabelForNextNode(loopEntry);
    assert tree.getStatement() != null;
    scan(tree.getStatement(), p);

    // Condition
    addLabelForNextNode(conditionStart);
    assert tree.getCondition() != null;
    Node condition = unbox(scan(tree.getCondition(), p));
    condition.setIsLoopCondition(true);
    ConditionalJump cjump = new ConditionalJump(loopEntry, loopExit);
    extendWithExtendedNode(cjump);

    // Loop exit
    addLabelForNextNode(loopExit);

    breakTargetLC = oldBreakTargetLC;
    continueTargetLC = oldContinueTargetLC;

    return null;
  }

  @Override
  public Node visitWhileLoop(WhileLoopTree tree, Void p) {
    Name parentLabel = getLabel(getCurrentPath());

    Label loopEntry = new Label();
    Label loopExit = new Label();

    // If the loop is a labeled statement, then its continue target is identical for continues
    // with no label and continues with the loop's label.
    Label conditionStart;
    if (parentLabel != null) {
      conditionStart = continueLabels.get(parentLabel);
    } else {
      conditionStart = new Label();
    }

    LabelCell oldBreakTargetLC = breakTargetLC;
    breakTargetLC = new LabelCell(loopExit);

    LabelCell oldContinueTargetLC = continueTargetLC;
    continueTargetLC = new LabelCell(conditionStart);

    // Condition
    addLabelForNextNode(conditionStart);
    assert tree.getCondition() != null;
    // Determine whether the loop condition has the constant value true, according to the
    // compiler logic.
    boolean isCondConstTrue = TreeUtils.isExprConstTrue(tree.getCondition());

    Node condition = unbox(scan(tree.getCondition(), p));
    condition.setIsLoopCondition(true);

    if (!isCondConstTrue) {
      // If the loop condition does not have the constant value true, the control flow is
      // split into two branches.
      ConditionalJump cjump = new ConditionalJump(loopEntry, loopExit);
      extendWithExtendedNode(cjump);
    }

    // Loop body
    addLabelForNextNode(loopEntry);
    assert tree.getStatement() != null;
    scan(tree.getStatement(), p);

    if (isCondConstTrue) {
      // The condition has the constant value true, so we can directly jump back to the loop
      // entry.
      extendWithExtendedNode(new UnconditionalJump(loopEntry));
    } else {
      // Otherwise, jump back to evaluate the condition.
      extendWithExtendedNode(new UnconditionalJump(conditionStart));
    }

    // Loop exit
    addLabelForNextNode(loopExit);

    breakTargetLC = oldBreakTargetLC;
    continueTargetLC = oldContinueTargetLC;

    return null;
  }

  @Override
  public Node visitForLoop(ForLoopTree tree, Void p) {
    Name parentLabel = getLabel(getCurrentPath());

    Label conditionStart = new Label();
    Label loopEntry = new Label();
    Label loopExit = new Label();

    // If the loop is a labeled statement, then its continue target is identical for continues
    // with no label and continues with the loop's label.
    Label updateStart;
    if (parentLabel != null) {
      updateStart = continueLabels.get(parentLabel);
    } else {
      updateStart = new Label();
    }

    LabelCell oldBreakTargetLC = breakTargetLC;
    breakTargetLC = new LabelCell(loopExit);

    LabelCell oldContinueTargetLC = continueTargetLC;
    continueTargetLC = new LabelCell(updateStart);

    // Initializer
    for (StatementTree init : tree.getInitializer()) {
      scan(init, p);
    }

    // Condition
    addLabelForNextNode(conditionStart);
    if (tree.getCondition() != null) {
      Node condition = unbox(scan(tree.getCondition(), p));
      condition.setIsLoopCondition(true);
      ConditionalJump cjump = new ConditionalJump(loopEntry, loopExit);
      extendWithExtendedNode(cjump);
    }

    // Loop body
    addLabelForNextNode(loopEntry);
    assert tree.getStatement() != null;
    scan(tree.getStatement(), p);

    // Update
    addLabelForNextNode(updateStart);
    for (ExpressionStatementTree update : tree.getUpdate()) {
      scan(update, p);
    }

    extendWithExtendedNode(new UnconditionalJump(conditionStart));

    // Loop exit
    addLabelForNextNode(loopExit);

    breakTargetLC = oldBreakTargetLC;
    continueTargetLC = oldContinueTargetLC;

    return null;
  }

  @Override
  public Node visitEnhancedForLoop(EnhancedForLoopTree tree, Void p) {
    // see JLS 14.14.2
    Name parentLabel = getLabel(getCurrentPath());

    Label conditionStart = new Label();
    Label loopEntry = new Label();
    Label loopExit = new Label();

    // If the loop is a labeled statement, then its continue target is identical for continues
    // with no label and continues with the loop's label.
    Label updateStart;
    if (parentLabel != null) {
      updateStart = continueLabels.get(parentLabel);
    } else {
      updateStart = new Label();
    }

    LabelCell oldBreakTargetLC = breakTargetLC;
    breakTargetLC = new LabelCell(loopExit);

    LabelCell oldContinueTargetLC = continueTargetLC;
    continueTargetLC = new LabelCell(updateStart);

    // Distinguish loops over Iterables from loops over arrays.

    VariableTree variable = tree.getVariable();
    VariableElement variableElement = TreeUtils.elementFromDeclaration(variable);
    ExpressionTree expression = tree.getExpression();
    StatementTree statement = tree.getStatement();

    TypeMirror exprType = TreeUtils.typeOf(expression);

    if (types.isSubtype(exprType, iterableType)) {
      // Take the upper bound of a type variable or wildcard
      exprType = TypesUtils.upperBound(exprType);

      assert (exprType instanceof DeclaredType) : "an Iterable must be a DeclaredType";

      MemberSelectTree iteratorSelect = treeBuilder.buildIteratorMethodAccess(expression);
      handleArtificialTree(iteratorSelect);

      MethodInvocationTree iteratorCall = treeBuilder.buildMethodInvocation(iteratorSelect);
      handleArtificialTree(iteratorCall);

      VariableTree iteratorVariable =
          createIteratorVariableForEnhancedForLoop(iteratorCall, variableElement);
      handleArtificialTree(iteratorVariable);

      VariableDeclarationNode iteratorVariableDecl = new VariableDeclarationNode(iteratorVariable);
      iteratorVariableDecl.setInSource(false);

      extendWithNode(iteratorVariableDecl);

      Node expressionNode = scan(expression, p);

      // As for an invocation in source code, the method access throws the NullPointerException
      // for a null receiver, so every exceptional successor of the invocation has a non-null
      // receiver.  The same holds for hasNext() and next() below.
      MethodInvocationNode iteratorCallNode =
          extendWithArtificialCall(iteratorCall, expressionNode, NullReceiver.THROWS);

      translateAssignment(
          iteratorVariable, new LocalVariableNode(iteratorVariable), iteratorCallNode);

      // Test the loop ending condition
      addLabelForNextNode(conditionStart);
      IdentifierTree iteratorUse1 = treeBuilder.buildVariableUse(iteratorVariable);
      handleArtificialTree(iteratorUse1);

      LocalVariableNode iteratorReceiverNode = new LocalVariableNode(iteratorUse1);
      iteratorReceiverNode.setInSource(false);
      extendWithNode(iteratorReceiverNode);

      MemberSelectTree hasNextSelect = treeBuilder.buildHasNextMethodAccess(iteratorUse1);
      handleArtificialTree(hasNextSelect);

      MethodInvocationTree hasNextCall = treeBuilder.buildMethodInvocation(hasNextSelect);
      handleArtificialTree(hasNextCall);

      // The iterator is null only if iterator() returned null, and in that case the first call to
      // hasNext() throws NullPointerException.  The edge is kept because the CFG builder does not
      // know whether iterator() can return null:  it treats the result of iterator() like the
      // result of any other method invocation in source code, such as `getList().size()`, whose
      // dereference also has a NullPointerException edge.  Later calls cannot throw
      // NullPointerException, but the CFG has a single node for every call to hasNext(), so it
      // treats every call as possibly throwing it.  A client that examines the exception types of
      // edges sees this edge.  For example, the Resource Leak Checker, when its
      // -AresourceLeakIgnoredExceptions option does not ignore NullPointerException, may report
      // a resource that is open across the loop as leaked along this edge, even if iterator()
      // never returns null.  That is the same over-approximation that it makes for a source-code
      // dereference of a method's result.
      extendWithArtificialCall(hasNextCall, iteratorReceiverNode, NullReceiver.THROWS);
      extendWithExtendedNode(new ConditionalJump(loopEntry, loopExit));

      // Loop body, starting with declaration of the loop iteration variable
      addLabelForNextNode(loopEntry);
      extendWithNode(new VariableDeclarationNode(variable));

      IdentifierTree iteratorUse2 = treeBuilder.buildVariableUse(iteratorVariable);
      handleArtificialTree(iteratorUse2);

      LocalVariableNode iteratorReceiverNode2 = new LocalVariableNode(iteratorUse2);
      iteratorReceiverNode2.setInSource(false);
      extendWithNode(iteratorReceiverNode2);

      MemberSelectTree nextSelect = treeBuilder.buildNextMethodAccess(iteratorUse2);
      handleArtificialTree(nextSelect);

      MethodInvocationTree nextCall = treeBuilder.buildMethodInvocation(nextSelect);
      handleArtificialTree(nextCall);

      MethodInvocationNode nextCallNode =
          // hasNext() was just called on the same iterator, so the iterator is not null.
          extendWithArtificialCall(nextCall, iteratorReceiverNode2, NullReceiver.IMPOSSIBLE);
      // If the type of iteratorVariable is a capture, its type tree may be missing
      // annotations, so save the expression in the node so that the full type can be
      // found later.
      nextCallNode.setIterableExpression(expression);
      nextCallNode.setEnhancedForLoop(tree);

      AssignmentNode assignNode =
          translateAssignment(variable, new LocalVariableNode(variable), nextCallNode);
      // If the return type of next() is a boxed primitive type and the loop variable is a
      // primitive, the assignment unboxes the result of next().  Save the iterable expression in
      // the unboxing conversion, too.
      setLoopOfBoxingConversion(assignNode.getExpression(), nextCallNode, tree);

      assert statement != null;
      scan(statement, p);

      // Loop back edge
      addLabelForNextNode(updateStart);
      extendWithExtendedNode(new UnconditionalJump(conditionStart));

    } else {
      // TODO: Shift any labels after the initialization of the
      // temporary array variable.

      VariableTree arrayVariable =
          createArrayVariableForEnhancedForLoop(expression, variableElement);
      handleArtificialTree(arrayVariable);

      VariableDeclarationNode arrayVariableNode = new VariableDeclarationNode(arrayVariable);
      arrayVariableNode.setInSource(false);
      extendWithNode(arrayVariableNode);
      Node expressionNode = scan(expression, p);

      translateAssignment(arrayVariable, new LocalVariableNode(arrayVariable), expressionNode)
          .setDesugaredFromEnhancedArrayForLoop();

      // Declare and initialize the loop index variable
      TypeMirror intType = types.getPrimitiveType(TypeKind.INT);

      LiteralTree zero = treeBuilder.buildLiteral(0);
      handleArtificialTree(zero);

      VariableTree indexVariable =
          treeBuilder.buildVariableDecl(
              intType, uniqueName("index"), variableElement.getEnclosingElement(), zero);
      handleArtificialTree(indexVariable);
      VariableDeclarationNode indexVariableNode = new VariableDeclarationNode(indexVariable);
      indexVariableNode.setInSource(false);
      extendWithNode(indexVariableNode);
      IntegerLiteralNode zeroNode = new IntegerLiteralNode(zero);
      extendWithNode(zeroNode);

      translateAssignment(indexVariable, new LocalVariableNode(indexVariable), zeroNode);

      // The array variable is never reassigned, so only the first access to its length can throw
      // NullPointerException.  Represent that first access before the loop, and represent the
      // access in the loop condition without the exception.
      if (mayBeNull(expressionNode)) {
        extendWithArrayLengthAccess(arrayVariable, true);
      }

      // Compare index to array length
      addLabelForNextNode(conditionStart);
      IdentifierTree indexUse1 = treeBuilder.buildVariableUse(indexVariable);
      handleArtificialTree(indexUse1);
      LocalVariableNode indexNode1 = new LocalVariableNode(indexUse1);
      indexNode1.setInSource(false);
      extendWithNode(indexNode1);

      // This length access cannot throw NullPointerException; see above.  The element access below
      // is safe due to the bounds check and the synthetic array temp not being reassigned.
      FieldAccessNode lengthAccessNode = extendWithArrayLengthAccess(arrayVariable, false);
      MemberSelectTree lengthSelect = (MemberSelectTree) lengthAccessNode.getTree();

      BinaryTree lessThan = treeBuilder.buildLessThan(indexUse1, lengthSelect);
      handleArtificialTree(lessThan);

      LessThanNode lessThanNode = new LessThanNode(lessThan, indexNode1, lengthAccessNode);
      lessThanNode.setInSource(false);
      extendWithNode(lessThanNode);
      extendWithExtendedNode(new ConditionalJump(loopEntry, loopExit));

      // Loop body, starting with declaration of the loop iteration variable
      addLabelForNextNode(loopEntry);
      extendWithNode(new VariableDeclarationNode(variable));

      IdentifierTree arrayUse2 = treeBuilder.buildVariableUse(arrayVariable);
      handleArtificialTree(arrayUse2);
      LocalVariableNode arrayNode2 = new LocalVariableNode(arrayUse2);
      arrayNode2.setInSource(false);
      extendWithNode(arrayNode2);

      IdentifierTree indexUse2 = treeBuilder.buildVariableUse(indexVariable);
      handleArtificialTree(indexUse2);
      LocalVariableNode indexNode2 = new LocalVariableNode(indexUse2);
      indexNode2.setInSource(false);
      extendWithNode(indexNode2);

      ArrayAccessTree arrayAccess = treeBuilder.buildArrayAccess(arrayUse2, indexUse2);
      handleArtificialTree(arrayAccess);
      ArrayAccessNode arrayAccessNode = new ArrayAccessNode(arrayAccess, arrayNode2, indexNode2);
      arrayAccessNode.setArrayExpression(expression);
      arrayAccessNode.setEnhancedForLoop(tree);
      arrayAccessNode.setInSource(false);
      extendWithNode(arrayAccessNode);
      AssignmentNode arrayAccessAssignNode =
          translateAssignment(variable, new LocalVariableNode(variable), arrayAccessNode);
      // If the loop variable's type and the array's component type differ by a boxing or
      // unboxing conversion, treat that conversion as an iterator.
      setLoopOfBoxingConversion(arrayAccessAssignNode.getExpression(), arrayAccessNode, tree);

      assert statement != null;
      scan(statement, p);

      // Loop back edge
      addLabelForNextNode(updateStart);

      IdentifierTree indexUse3 = treeBuilder.buildVariableUse(indexVariable);
      handleArtificialTree(indexUse3);
      LocalVariableNode indexNode3 = new LocalVariableNode(indexUse3);
      indexNode3.setInSource(false);
      extendWithNode(indexNode3);

      LiteralTree oneTree = treeBuilder.buildLiteral(1);
      handleArtificialTree(oneTree);
      Node one = new IntegerLiteralNode(oneTree);
      one.setInSource(false);
      extendWithNode(one);

      BinaryTree addOneTree = treeBuilder.buildBinary(intType, Tree.Kind.PLUS, indexUse3, oneTree);
      handleArtificialTree(addOneTree);
      Node addOneNode = new NumericalAdditionNode(addOneTree, indexNode3, one);
      addOneNode.setInSource(false);
      extendWithNode(addOneNode);

      AssignmentTree assignTree = treeBuilder.buildAssignment(indexUse3, addOneTree);
      handleArtificialTree(assignTree);
      Node assignNode = new AssignmentNode(assignTree, indexNode3, addOneNode);
      assignNode.setInSource(false);
      extendWithNode(assignNode);

      extendWithExtendedNode(new UnconditionalJump(conditionStart));
    }

    // Loop exit
    addLabelForNextNode(loopExit);

    breakTargetLC = oldBreakTargetLC;
    continueTargetLC = oldContinueTargetLC;

    return null;
  }

  /**
   * Returns true if the value of the given node may be null. Returns false only if the kind of the
   * node guarantees that its value is never null, whatever the values of variables. For example,
   * {@code this}, the result of {@code new}, and a call to {@code Integer.valueOf} are never null.
   * An enum constant may be null, because it can be read during class initialization before it is
   * assigned. A type name, as in {@code String.valueOf(x)}, is never null because it has no value.
   * A final or multi-catch exception parameter is never null, because it holds the caught exception
   * and cannot be reassigned.
   *
   * @param node a node of reference type, or a type name
   * @return true if the value of the node may be null; false if it is never null
   */
  private boolean mayBeNull(Node node) {
    if (node instanceof LocalVariableNode local) {
      VariableElement var = local.getElement();
      return !(var.getKind() == ElementKind.EXCEPTION_PARAMETER
          && (var.getModifiers().contains(Modifier.FINAL)
              || var.asType().getKind() == TypeKind.UNION));
    }
    if (node instanceof ThisNode
        || node instanceof SuperNode
        || node instanceof ClassNameNode
        || node instanceof ObjectCreationNode
        || node instanceof ArrayCreationNode
        || node instanceof StringLiteralNode
        || node instanceof StringConcatenateNode
        || node instanceof FunctionalInterfaceNode) {
      return false;
    } else if (node instanceof FieldAccessNode fieldAccess) {
      // A class literal, a qualified `this`, or a qualified `super`.
      String fieldName = fieldAccess.getFieldName();
      return !(fieldName.equals("class") || fieldName.equals("this") || fieldName.equals("super"));
    } else if (node instanceof MethodInvocationNode invocation) {
      return !isBoxedPrimitiveValueOf(invocation.getTarget().getMethod());
    } else if (node instanceof TypeCastNode cast) {
      return mayBeNull(cast.getOperand());
    } else if (node instanceof TernaryExpressionNode ternary) {
      return mayBeNull(ternary.getThenOperand()) || mayBeNull(ternary.getElseOperand());
    } else if (node instanceof SwitchExpressionNode switchExpression) {
      return !neverNullSwitchExpressions.contains(switchExpression);
    } else if (node instanceof AssignmentNode assignment) {
      return mayBeNull(assignment.getExpression());
    } else {
      return true;
    }
  }

  /**
   * Returns true if the given method is a static {@code valueOf} method of a boxed primitive type,
   * such as {@code Integer.valueOf}. Such a method never returns null.
   *
   * @param method a method
   * @return true if the method is a static {@code valueOf} method of a boxed primitive type
   */
  private static boolean isBoxedPrimitiveValueOf(ExecutableElement method) {
    return ElementUtils.isStatic(method)
        && method.getSimpleName().contentEquals("valueOf")
        && TypesUtils.isBoxedPrimitive(method.getEnclosingElement().asType());
  }

  /**
   * Returns true if accessing the given member through the given receiver may throw a {@code
   * NullPointerException}.
   *
   * @param member the accessed field or method
   * @param receiver the receiver of the access
   * @return true if the access may throw a {@code NullPointerException}
   */
  private boolean accessMayThrowNullPointerException(Element member, Node receiver) {
    return !ElementUtils.isStatic(member) && mayBeNull(receiver);
  }

  /**
   * Returns the given type without its primary annotations, but with the annotations on its type
   * arguments and array components. A variable declared with the result is refined by its
   * initializer, like a local variable whose declared type has no primary annotations. Returns
   * {@code type} itself if it is neither an array type nor a declared type. Does not side-effect
   * {@code type}.
   *
   * @param type a type
   * @return the type without its primary annotations; may be {@code type} itself
   */
  protected TypeMirror withoutPrimaryAnnotations(TypeMirror type) {
    if (type instanceof ArrayType arrayType) {
      // Create a new, unannotated type.  Do not call types.getArrayType, which throws an exception
      // if the component type is a union type.  That is the case for the type of `toArray(e)`, for
      // a multi-catch parameter `e` and a method `<T> T[] toArray(T... elements)`.
      return new Type.ArrayType((Type) arrayType.getComponentType(), ((Type) type).tsym);
    } else if (type instanceof DeclaredType declaredType) {
      TypeElement typeElement = (TypeElement) declaredType.asElement();
      TypeMirror[] typeArgs = declaredType.getTypeArguments().toArray(new TypeMirror[0]);
      TypeMirror enclosingType = declaredType.getEnclosingType();
      if (enclosingType instanceof DeclaredType enclosingDeclaredType) {
        return types.getDeclaredType(enclosingDeclaredType, typeElement, typeArgs);
      } else {
        return types.getDeclaredType(typeElement, typeArgs);
      }
    } else {
      return type;
    }
  }

  /**
   * Returns the declaration of a new, uniquely named variable that holds the iterator of an
   * enhanced for loop over an {@code Iterable}.
   *
   * @param iteratorCall a call to {@code iterator()} on the iterable expression of an enhanced for
   *     loop; the call initializes the new variable
   * @param variableElement the element of the loop variable of the enhanced for loop; the new
   *     variable has the same enclosing element
   * @return the declaration of the new iterator variable
   */
  protected VariableTree createIteratorVariableForEnhancedForLoop(
      MethodInvocationTree iteratorCall, VariableElement variableElement) {
    TypeMirror iteratorType = withoutPrimaryAnnotations(TreeUtils.typeOf(iteratorCall));

    // Declare and initialize a new, unique iterator variable
    VariableTree iteratorVariable =
        treeBuilder.buildVariableDecl(
            iteratorType, // annotatedIteratorTypeTree,
            uniqueName("iter"),
            variableElement.getEnclosingElement(),
            iteratorCall);
    return iteratorVariable;
  }

  /**
   * Records the given enhanced for loop, and its iterable expression, in the boxing or unboxing
   * conversion of the loop's element within the expression that is assigned to the loop variable.
   * Does nothing if that expression contains no such conversion. For example, if {@code array} is
   * an {@code Integer[]}, then in {@code for (long x : array)}, the expression that is assigned to
   * {@code x} widens the unboxing conversion of the array access.
   *
   * @param assignedExpression the expression assigned to the loop's variable
   * @param element the loop's element, before any conversion: a call to {@code next()} or an array
   *     access
   * @param loop an enhanced for loop
   */
  @SuppressWarnings("interning:not.interned") // identity comparison of nodes
  private static void setLoopOfBoxingConversion(
      Node assignedExpression, Node element, EnhancedForLoopTree loop) {
    Node unwidened =
        assignedExpression instanceof WideningConversionNode widening
            ? widening.getOperand()
            : assignedExpression;
    if (unwidened != element && unwidened instanceof MethodInvocationNode conversion) {
      conversion.setIterableExpression(loop.getExpression());
      conversion.setEnhancedForLoop(loop);
    }
  }

  /**
   * Returns the declaration of a new, uniquely named variable that holds the array of an enhanced
   * for loop over an array.
   *
   * @param expression the expression, of array type, that an enhanced for loop iterates over; the
   *     expression initializes the new variable
   * @param variableElement the element of the loop variable of the enhanced for loop; the new
   *     variable has the same enclosing element
   * @return the declaration of the new array variable
   */
  protected VariableTree createArrayVariableForEnhancedForLoop(
      ExpressionTree expression, VariableElement variableElement) {
    TypeMirror arrayType = withoutPrimaryAnnotations(TreeUtils.typeOf(expression));

    // Declare and initialize a temporary array variable
    VariableTree arrayVariable =
        treeBuilder.buildVariableDecl(
            arrayType, uniqueName("array"), variableElement.getEnclosingElement(), expression);
    return arrayVariable;
  }

  /**
   * Extends the CFG with an access to the length of the array variable of an enhanced for loop.
   *
   * @param arrayVariable the array variable
   * @param mayThrowNullPointerException true if the access might throw a {@code
   *     NullPointerException}
   * @return the node for the access
   */
  private FieldAccessNode extendWithArrayLengthAccess(
      VariableTree arrayVariable, boolean mayThrowNullPointerException) {
    IdentifierTree arrayUse = treeBuilder.buildVariableUse(arrayVariable);
    handleArtificialTree(arrayUse);
    LocalVariableNode arrayNode = new LocalVariableNode(arrayUse);
    arrayNode.setInSource(false);
    extendWithNode(arrayNode);

    MemberSelectTree lengthSelect = treeBuilder.buildArrayLengthAccess(arrayUse);
    handleArtificialTree(lengthSelect);
    FieldAccessNode lengthAccessNode = new FieldAccessNode(lengthSelect, arrayNode);
    lengthAccessNode.setInSource(false);
    extendWithNode(lengthAccessNode, mayThrowNullPointerException);
    return lengthAccessNode;
  }

  @Override
  public Node visitLabeledStatement(LabeledStatementTree tree, Void p) {
    // This method can set the break target after generating all Nodes in the contained
    // statement, but it can't set the continue target, which may be in the middle of a
    // sequence of nodes. Labeled loops must look up and use the continue Labels.
    Name labelName = tree.getLabel();

    Label breakLabel = new Label(labelName + "_break");
    Label continueLabel = new Label(labelName + "_continue");

    breakLabels.put(labelName, breakLabel);
    continueLabels.put(labelName, continueLabel);

    scan(tree.getStatement(), p);

    addLabelForNextNode(breakLabel);

    breakLabels.remove(labelName);
    continueLabels.remove(labelName);

    return null;
  }

  // This visits a switch statement.
  // Switch expressions are visited by visitSwitchExpression17.
  @Override
  public Node visitSwitch(SwitchTree tree, Void p) {
    SwitchBuilder builder = new SwitchBuilder(tree);
    builder.build();
    return null;
  }

  /**
   * Helper class for handling switch statements and switch expressions, including all their
   * substatements such as case labels.
   */
  private final class SwitchBuilder {

    /**
     * The tree for the switch statement or switch expression. Its type is either {@link SwitchTree}
     * (for a switch statement) or {@code SwitchExpressionTree}.
     */
    private final Tree switchTree;

    /** The case trees of {@code switchTree}. */
    private final List<? extends CaseTree> caseTrees;

    /**
     * The Tree for the selector expression.
     *
     * <pre>
     *   switch ( <em>selector expression</em> ) { ... }
     * </pre>
     */
    private final ExpressionTree selectorExprTree;

    /** The type of {@link #selectorExprTree}. */
    private final TypeMirror selectorExprType;

    /** True if {@link #switchTree} has a {@code case null}. */
    private final boolean hasNullCaseLabel;

    /**
     * The index in {@link #caseTrees} of the first case that has a {@code null} label and is not a
     * default case, or -1 if there is none. A {@code case null, default} is a default case, which
     * the CFG tests last.
     */
    private final int nonDefaultNullCaseIndex;

    /** The labels for the case bodies. */
    private final Label[] caseBodyLabels;

    /**
     * The Node for the assignment of the switch selector expression to a synthetic local variable.
     */
    private AssignmentNode selectorExprAssignment;

    /** True if some result of the switch expression may be null. */
    private boolean someResultMayBeNull = false;

    /**
     * If {@link #switchTree} is a switch expression, then this is a result variable: the synthetic
     * variable that all results of {@code #switchTree} are assigned to. Otherwise, this is null.
     */
    private @Nullable VariableTree switchExprVarTree;

    /**
     * True if the CFG built so far contains code that might have side effects, such as the guard of
     * some case of {@link #switchTree} or a record accessor that a deconstruction pattern invokes,
     * that calls a method that is not side-effect-free, after the evaluation of the selector
     * expression. If so, the selector expression might no longer denote the value that the switch
     * tests.
     */
    private boolean sideEffectSinceSelector = false;

    /**
     * True if the CFG built so far contains code that might have side effects that the CFG does not
     * represent, such as a deconstruction pattern that calls a record accessor that is not
     * side-effect-free, after the evaluation of the selector expression. If so, a store's value for
     * the switch temporary variable might be stale.
     */
    private boolean unrepresentedSideEffectSinceSelector = false;

    /**
     * Records the side effects of evaluating a case label or a guard, which runs after the
     * evaluation of the selector expression, in {@link #sideEffectSinceSelector} and {@link
     * #unrepresentedSideEffectSinceSelector}.
     *
     * @param sideEffects the side effects of evaluating a case label or a guard, as computed by
     *     {@link SideEffectScanner#sideEffects}
     */
    private void noteSideEffects(SideEffectScanner.SideEffects sideEffects) {
      if (sideEffects.mightHaveSideEffects()) {
        sideEffectSinceSelector = true;
      }
      if (sideEffects == SideEffectScanner.SideEffects.UNREPRESENTED) {
        unrepresentedSideEffectSinceSelector = true;
      }
    }

    /**
     * Constructs a SwitchBuilder.
     *
     * @param switchTree a {@link SwitchTree} or a {@code SwitchExpressionTree}
     */
    private SwitchBuilder(Tree switchTree) {
      this.switchTree = switchTree;
      if (TreeUtils.isSwitchStatement(switchTree)) {
        SwitchTree switchStatementTree = (SwitchTree) switchTree;
        this.caseTrees = switchStatementTree.getCases();
        this.selectorExprTree = switchStatementTree.getExpression();
      } else {
        SwitchExpressionTree switchExpressionTree = (SwitchExpressionTree) switchTree;
        this.caseTrees = switchExpressionTree.getCases();
        this.selectorExprTree = switchExpressionTree.getExpression();
      }
      this.selectorExprType = TreeUtils.typeOf(selectorExprTree);
      this.hasNullCaseLabel = TreeUtils.hasNullCaseLabel(switchTree);
      int nullCaseIndex = -1;
      if (hasNullCaseLabel) {
        for (int i = 0; i < caseTrees.size(); i++) {
          CaseTree caseTree = caseTrees.get(i);
          if (!CaseUtils.isDefaultCaseTree(caseTree) && hasNullLabel(caseTree)) {
            nullCaseIndex = i;
            break;
          }
        }
      }
      this.nonDefaultNullCaseIndex = nullCaseIndex;
      // "+ 1" for the end of the switch, to which the last case falls through.
      this.caseBodyLabels = new Label[caseTrees.size() + 1];
    }

    /**
     * Builds up the CFG for the switchTree.
     *
     * @return if the switch is a switch expression, then a {@link SwitchExpressionNode}; otherwise,
     *     null
     */
    public @Nullable SwitchExpressionNode build() {
      LabelCell oldBreakTargetLC = breakTargetLC;
      LabelCell oldYieldTargetLC = yieldTargetLC;
      breakTargetLC = new LabelCell(new Label());
      if (!TreeUtils.isSwitchStatement(switchTree)) {
        // A yield statement leaves the innermost enclosing switch expression.
        yieldTargetLC = breakTargetLC;
      }
      int numCases = caseTrees.size();

      for (int i = 0; i < numCases; ++i) {
        caseBodyLabels[i] = new Label();
      }
      caseBodyLabels[numCases] = breakTargetLC.peekLabel();

      buildSelector();

      buildSwitchExpressionVar();

      if (TreeUtils.isSwitchStatement(switchTree)) {
        // It's a switch statement, not a switch expression.
        extendWithNode(
            new MarkerNode(
                switchTree,
                "start of switch statement #" + TreeUtils.treeUids.get(switchTree),
                env.getTypeUtils()));
      }

      // JLS 14.11.2
      // https://docs.oracle.com/javase/specs/jls/se25/html/jls-14.html#jls-14.11.2
      // states "For compatibility reasons, switch statements that are not enhanced switch
      // statements are not required to be exhaustive".
      // Switch expressions and enhanced switch statements are exhaustive.
      boolean switchExprOrEnhanced =
          !TreeUtils.isSwitchStatement(switchTree)
              || TreeUtils.isEnhancedSwitchStatement((SwitchTree) switchTree);
      // Build CFG for the cases.
      int defaultIndex = -1;
      for (int i = 0; i < numCases; ++i) {
        CaseTree caseTree = caseTrees.get(i);
        if (CaseUtils.isDefaultCaseTree(caseTree)) {
          // Per the Java Language Specification, the checks of all cases must happen
          // before the default case, no matter where `default:` is written.  Therefore,
          // build the default case last.
          defaultIndex = i;
        } else if (i == numCases - 1 && defaultIndex == -1) {
          // This is the last case, and there is no default case.
          // Switch expressions and enhanced switch statements are exhaustive.
          buildCase(caseTree, i, switchExprOrEnhanced);
        } else {
          buildCase(caseTree, i, false);
        }
      }

      if (defaultIndex != -1) {
        // The checks of all cases must happen before the default case, therefore we build
        // the default case last.
        // Fallthrough is still handled correctly with the caseBodyLabels.
        buildCase(caseTrees.get(defaultIndex), defaultIndex, false);
      }

      addLabelForNextNode(breakTargetLC.peekLabel());
      breakTargetLC = oldBreakTargetLC;
      yieldTargetLC = oldYieldTargetLC;
      if (TreeUtils.isSwitchStatement(switchTree)) {
        // It's a switch statement, not a switch expression.
        extendWithNode(
            new MarkerNode(
                switchTree,
                "end of switch statement #" + TreeUtils.treeUids.get(switchTree),
                env.getTypeUtils()));
      }

      if (switchTree instanceof SwitchExpressionTree switchExpressionTree) {
        // It's a switch expression, not a switch statement.
        IdentifierTree switchExprVarUseTree = treeBuilder.buildVariableUse(switchExprVarTree);
        handleArtificialTree(switchExprVarUseTree);

        LocalVariableNode switchExprVarUseNode = new LocalVariableNode(switchExprVarUseTree);
        switchExprVarUseNode.setInSource(false);
        extendWithNode(switchExprVarUseNode);
        SwitchExpressionNode switchExpressionNode =
            new SwitchExpressionNode(
                TreeUtils.typeOf(switchTree), switchExpressionTree, switchExprVarUseNode);
        extendWithNode(switchExpressionNode);
        if (!someResultMayBeNull) {
          neverNullSwitchExpressions.add(switchExpressionNode);
        }
        return switchExpressionNode;
      } else {
        return null;
      }
    }

    /**
     * Builds the CFG for the selector expression. It also creates a synthetic variable and assigns
     * the selector expression to the variable. This assignment node is stored in {@link
     * #selectorExprAssignment}. It can later be used to refine the selector expression in case
     * bodies.
     *
     * <p>If the switch has no {@code case null} label, a null selector throws {@code
     * NullPointerException}. This method unboxes a selector to which unboxing conversion applies,
     * such as one whose type is {@code Integer}, a type variable such as {@code T extends Integer},
     * or an intersection type such as {@code Integer & Comparable<Integer>} (see {@link
     * TypesUtils#boxedPrimitiveForUnboxing}), and the unboxing throws it. For any other reference
     * selector that might be null, the assigned expression is a {@link NullChkNode} of the selector
     * expression.
     *
     * <p>A {@link NullChkNode} of the selector expression, or the unboxing of it, refines the
     * selector expression to non-null. If a guard or a case label might change the value of the
     * selector expression (see {@link #matchingMayChangeSelector}), then that refinement could be
     * stale in a case body. In that case, this method neither unboxes nor null-checks the selector
     * expression; instead, it null-checks the synthetic variable, after the assignment to it. That
     * null check still throws NullPointerException if the selector is null.
     */
    private void buildSelector() {
      // Create a synthetic variable to which the switch selector expression will be assigned
      VariableTree selectorVarTree =
          treeBuilder.buildVariableDecl(
              selectorExprType,
              uniqueName("switch"),
              TreePathUtil.findNearestEnclosingElement(getCurrentPath()),
              null);
      handleArtificialTree(selectorVarTree);

      VariableDeclarationNode selectorVarNode = new VariableDeclarationNode(selectorVarTree);
      selectorVarNode.setInSource(false);
      extendWithNode(selectorVarNode);

      IdentifierTree selectorVarUseTree = treeBuilder.buildVariableUse(selectorVarTree);
      handleArtificialTree(selectorVarUseTree);

      LocalVariableNode selectorVarUseNode = new LocalVariableNode(selectorVarUseTree);
      selectorVarUseNode.setInSource(false);
      extendWithNode(selectorVarUseNode);

      Node selectorExprNode = scan(selectorExprTree, null);
      // If true, null-check the synthetic variable after the assignment to it, rather than
      // null-checking the selector expression.
      boolean nullCheckSelectorVar = false;
      // A switch without a null label throws NullPointerException when its selector is null.
      // If the switch has a `case null` label, a null selector does not throw a
      // NullPointerException, so do not unbox the selector.  Unboxing would insert a synthetic
      // method invocation on the selector, which would make dataflow treat the selector as non-null
      // and would make case refinement apply to the invocation rather than to the selector.
      if (!selectorExprType.getKind().isPrimitive() && !TreeUtils.hasNullCaseLabel(switchTree)) {
        if (matchingMayChangeSelector()) {
          nullCheckSelectorVar = mayBeNull(selectorExprNode);
        } else if (TypesUtils.isUnboxable(selectorExprType, types)) {
          // Unboxing throws the NullPointerException.
          selectorExprNode = unbox(selectorExprNode);
        } else if (mayBeNull(selectorExprNode)) {
          selectorExprNode = buildNullCheck(selectorExprTree, selectorExprNode);
        }
      }

      AssignmentTree assign = treeBuilder.buildAssignment(selectorVarUseTree, selectorExprTree);
      handleArtificialTree(assign);

      selectorExprAssignment = new AssignmentNode(assign, selectorVarUseNode, selectorExprNode);
      selectorExprAssignment.setInSource(false);
      extendWithNode(selectorExprAssignment);

      if (nullCheckSelectorVar) {
        IdentifierTree selectorVarUseTree2 = treeBuilder.buildVariableUse(selectorVarTree);
        handleArtificialTree(selectorVarUseTree2);
        LocalVariableNode selectorVarUseNode2 = new LocalVariableNode(selectorVarUseTree2);
        selectorVarUseNode2.setInSource(false);
        extendWithNode(selectorVarUseNode2);
        buildNullCheck(selectorVarUseTree2, selectorVarUseNode2);
      }
    }

    /**
     * Extends the CFG with a {@link NullChkNode}, which throws NullPointerException if its operand
     * is null.
     *
     * @param operandTree the tree for the operand of the null check
     * @param operandNode the node for the operand of the null check
     * @return the null check node
     */
    private NullChkNode buildNullCheck(ExpressionTree operandTree, Node operandNode) {
      UnaryTree nullCheckTree = treeBuilder.buildNullCheck(operandTree);
      handleArtificialTree(nullCheckTree);
      NullChkNode nullCheckNode = new NullChkNode(nullCheckTree, operandNode);
      nullCheckNode.setInSource(false);
      extendWithNodeWithException(nullCheckNode, nullPointerExceptionType);
      return nullCheckNode;
    }

    /**
     * Returns true if a guard or a case label of {@link #switchTree} might change the value of the
     * selector expression, after the selector value has been assigned to the synthetic variable.
     * That is the case if other code might change the value of the selector expression, and some
     * guard or case label might have side effects according to {@link SideEffectScanner}. A case
     * label has side effects if it is a deconstruction pattern that invokes a record accessor that
     * might have side effects.
     *
     * <p>If this returns true, the null check of the selector must not refine the selector
     * expression: the selector expression might no longer evaluate to the value that the labels are
     * matched against.
     *
     * @return true if a guard or a case label might change the value of the selector expression
     */
    private boolean matchingMayChangeSelector() {
      if (!selectorMayBeChangedByOtherCode()) {
        return false;
      }
      for (CaseTree caseTree : caseTrees) {
        for (Tree label : CaseUtils.getLabels(caseTree)) {
          if (SideEffectScanner.sideEffects(label, annotationProvider).mightHaveSideEffects()) {
            return true;
          }
        }
        ExpressionTree guardTree = CaseUtils.getGuard(caseTree);
        if (guardTree != null
            && SideEffectScanner.sideEffects(guardTree, annotationProvider)
                .mightHaveSideEffects()) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns true if other code might change the value of the selector expression. That is the
     * case if the selector expression can be assigned by other code, or if it contains a method
     * call, whose result might depend on state that other code changes.
     *
     * @return true if other code might change the value of the selector expression
     */
    private boolean selectorMayBeChangedByOtherCode() {
      JavaExpression selectorExpr = JavaExpression.fromTree(selectorExprTree);
      return selectorExpr.isAssignableByOtherCode()
          || selectorExpr.containsOfClass(MethodCall.class);
    }

    /**
     * If {@link #switchTree} is a switch expression tree, this method creates a synthetic variable
     * whose value is the value of the switch expression.
     */
    private void buildSwitchExpressionVar() {
      if (TreeUtils.isSwitchStatement(switchTree)) {
        // A switch statement does not have a value, so do nothing.
        return;
      }
      TypeMirror switchExprType = TreeUtils.typeOf(switchTree);
      switchExprVarTree =
          treeBuilder.buildVariableDecl(
              switchExprType,
              uniqueName("switchExpr"),
              TreePathUtil.findNearestEnclosingElement(getCurrentPath()),
              null);
      handleArtificialTree(switchExprVarTree);

      VariableDeclarationNode switchExprVarNode = new VariableDeclarationNode(switchExprVarTree);
      switchExprVarNode.setInSource(false);
      extendWithNode(switchExprVarNode);
    }

    /**
     * Returns the nodes of a guard that might have a side effect (see {@link
     * SideEffectScanner#nodeMightHaveSideEffects}), or null if there are none. The caller has just
     * built the nodes of a guard that might have a side effect. If no node of the guard has a side
     * effect, then the side effect occurs at no node, and the result is null.
     *
     * @param guardStart the index in {@link #nodeList} of the first extended node of the guard
     * @return the nodes of the guard that might have a side effect, or null if there are none
     */
    private @Nullable Set<Node> guardSideEffectNodes(int guardStart) {
      Set<Node> result = Collections.newSetFromMap(new IdentityHashMap<>());
      for (ExtendedNode extendedNode : nodeList.subList(guardStart, nodeList.size())) {
        if (extendedNode instanceof NodeHolder
            || extendedNode instanceof NodeWithExceptionsHolder) {
          Node node = extendedNode.getNode();
          if (SideEffectScanner.nodeMightHaveSideEffects(node, annotationProvider)) {
            result.add(node);
          }
        }
      }
      return result.isEmpty() ? null : result;
    }

    /**
     * Returns true if the label of {@code caseTree} matches every value of the selector expression
     * that is tested against it. This is true of a pattern that matches every non-null value of the
     * selector expression's type, if a null selector expression is not tested against it. (Without
     * a {@code case null}, a null selector expression causes a NullPointerException before any case
     * is tested. A {@code case null} that the CFG tests before {@code caseTree} matches a null
     * selector expression.)
     *
     * @param caseTree a case of {@link #switchTree}
     * @param index the index of {@code caseTree} in {@link #caseTrees}
     * @return true if the label of {@code caseTree} matches every value of the selector expression
     *     that is tested against it
     */
    private boolean labelAlwaysMatches(CaseTree caseTree, int index) {
      List<? extends Tree> labels = CaseUtils.getLabels(caseTree);
      if (labels.size() != 1 || selectorExprType.getKind().isPrimitive()) {
        return false;
      }
      if (!matchesEveryNonNullValue(labels.get(0), selectorExprType)) {
        return false;
      }
      if (!hasNullCaseLabel) {
        return true;
      }
      // The CFG tests the cases in order, except that it tests the default case (which might be
      // `case null, default`) last.
      return 0 <= nonDefaultNullCaseIndex && nonDefaultNullCaseIndex < index;
    }

    /**
     * Returns true if {@code caseTree} has a {@code null} label.
     *
     * @param caseTree a case tree
     * @return true if {@code caseTree} has a {@code null} label
     */
    private static boolean hasNullLabel(CaseTree caseTree) {
      for (Tree label : CaseUtils.getLabels(caseTree)) {
        if (label.getKind() == Tree.Kind.NULL_LITERAL) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns true if {@code pattern} matches every non-null value of type {@code type}. This is
     * true of a type pattern whose type is a supertype of {@code type}, and of a record pattern
     * whose type is a supertype of {@code type} and whose nested patterns are unconditional for the
     * types of the record components.
     *
     * @param pattern a pattern
     * @param type the type of the values that are tested against {@code pattern}
     * @return true if {@code pattern} matches every non-null value of type {@code type}
     */
    private boolean matchesEveryNonNullValue(Tree pattern, TypeMirror type) {
      if (pattern instanceof BindingPatternTree bindingPattern) {
        TypeMirror patternType = TreeUtils.typeOf(bindingPattern.getVariable());
        if (type.getKind().isPrimitive()) {
          // Avoid treating a primitive widening conversion, such as int to float, as a subtype.
          return types.isSameType(type, patternType);
        }
        return TypesUtils.isErasedSubtype(type, patternType, types);
      }
      if (!TreeUtils.isDeconstructionPatternTree(pattern)) {
        return false;
      }
      if (!(TreeUtils.typeOf(pattern) instanceof DeclaredType recordType)
          || !TypesUtils.isErasedSubtype(type, recordType, types)) {
        return false;
      }
      List<? extends RecordComponentElement> components =
          ((TypeElement) recordType.asElement()).getRecordComponents();
      List<? extends Tree> nestedPatterns = DeconstructionPatternUtils.getNestedPatterns(pattern);
      if (components.size() != nestedPatterns.size()) {
        return false;
      }
      for (int i = 0; i < components.size(); i++) {
        TypeMirror componentType = types.asMemberOf(recordType, components.get(i));
        Tree nestedPattern = nestedPatterns.get(i);
        // A nested type pattern that matches every non-null value also matches null.  A nested
        // record pattern does not match null.
        boolean unconditional =
            nestedPattern.getKind().name().equals("ANY_PATTERN")
                || (nestedPattern instanceof BindingPatternTree
                    && matchesEveryNonNullValue(nestedPattern, componentType));
        if (!unconditional) {
          return false;
        }
      }
      return true;
    }

    /**
     * Builds the CFG for the given case tree.
     *
     * @param caseTree a case tree whose CFG to build
     * @param index the index of the case tree in {@link #caseBodyLabels}
     * @param isLastCaseOfExhaustive true if this is the last case of an exhaustive switch statement
     *     or switch expression that has no default case. The CFG omits the test of this case's
     *     labels, but not of the labels of the switch's earlier cases.
     */
    private void buildCase(CaseTree caseTree, int index, boolean isLastCaseOfExhaustive) {
      boolean isDefaultCase = CaseUtils.isDefaultCaseTree(caseTree);

      Label thisBodyLabel = caseBodyLabels[index];
      Label nextBodyLabel = caseBodyLabels[index + 1];
      // The target when the labels do not match or the guard is false.
      Label nextCaseLabel = new Label();

      // Handle the case labels and the guard.
      if (!isDefaultCase) {
        ArrayList<Node> exprs = new ArrayList<>();
        boolean labelsMightHaveSideEffects = false;
        for (Tree exprTree : CaseUtils.getLabels(caseTree)) {
          exprs.add(scan(exprTree, null));
          SideEffectScanner.SideEffects labelSideEffects =
              SideEffectScanner.sideEffects(exprTree, annotationProvider);
          if (labelSideEffects.mightHaveSideEffects()) {
            // Matching a record pattern invokes record accessors, which might have side effects,
            // even if the match fails.  sideEffects also examines nested record patterns.
            labelsMightHaveSideEffects = true;
          }
          noteSideEffects(labelSideEffects);
        }

        ExpressionTree guardTree = CaseUtils.getGuard(caseTree);
        SideEffectScanner.SideEffects guardSideEffects =
            guardTree == null
                ? SideEffectScanner.SideEffects.NONE
                : SideEffectScanner.sideEffects(guardTree, annotationProvider);
        boolean guardMightHaveSideEffects = guardSideEffects.mightHaveSideEffects();

        // If true, the labels are not tested.
        boolean labelsUntested = isLastCaseOfExhaustive || labelAlwaysMatches(caseTree, index);
        CaseNode caseNode =
            new CaseNode(
                caseTree,
                selectorExprAssignment,
                exprs,
                labelsUntested,
                sideEffectSinceSelector,
                unrepresentedSideEffectSinceSelector,
                labelsMightHaveSideEffects,
                guardMightHaveSideEffects,
                env.getTypeUtils());
        extendWithNode(caseNode);
        if (!labelsUntested) {
          Label labelsMatchLabel = new Label();
          extendWithExtendedNode(new ConditionalJump(labelsMatchLabel, nextCaseLabel));
          addLabelForNextNode(labelsMatchLabel);
        }

        // The guard is evaluated only if the labels match.
        if (guardTree != null) {
          int guardStart = nodeList.size();
          unbox(scan(guardTree, null));
          noteSideEffects(guardSideEffects);
          if (guardMightHaveSideEffects) {
            caseNode.setGuardSideEffectNodes(guardSideEffectNodes(guardStart));
          }
          if (!isLastCaseOfExhaustive) {
            extendWithExtendedNode(new ConditionalJump(thisBodyLabel, nextCaseLabel));
          } else {
            // If the guard of the last case of an exhaustive switch is false, no case matches and
            // the switch throws a MatchException.
            Label guardFalseLabel = new Label();
            extendWithExtendedNode(new ConditionalJump(thisBodyLabel, guardFalseLabel));
            addLabelForNextNode(guardFalseLabel);
            NodeWithExceptionsHolder exNode =
                extendWithNodeWithException(
                    new MarkerNode(caseTree, "no case matches", env.getTypeUtils()),
                    getMatchExceptionType());
            exNode.setTerminatesExecution(true);
          }
        }
      }

      // Handle the case body
      addLabelForNextNode(thisBodyLabel);
      if (caseTree.getStatements() != null) {
        // This is a switch labeled statement group.
        // A "switch labeled statement group" is a "case L:" label along with its code.
        // The code either ends with a "yield" statement, or it falls through.
        for (StatementTree stmt : caseTree.getStatements()) {
          scan(stmt, null);
        }
        // Handle possible fallthrough by adding jump to next body.  The jump is necessary even for
        // the default case, whose CFG is built last but which might not be written last.
        extendWithExtendedNode(new UnconditionalJump(nextBodyLabel));
      } else {
        // This is either the default case or a switch labeled rule (which appears in a
        // switch expression).
        // A "switch labeled rule" is a "case L ->" label along with its code.
        Tree bodyTree = caseTree.getBody();
        if (!TreeUtils.isSwitchStatement(switchTree)
            && bodyTree instanceof ExpressionTree bodyExprTree) {
          buildSwitchExpressionResult(bodyExprTree);
        } else {
          scan(bodyTree, null);
          // Switch rules never fall through so add jump to the break target.
          assert breakTargetLC != null : "no target for case statement";
          extendWithExtendedNode(new UnconditionalJump(breakTargetLC.accessLabel()));
        }
      }

      addLabelForNextNode(nextCaseLabel);
    }

    /**
     * Does the following for the result expression of a switch expression, {@code
     * resultExpression}:
     *
     * <ol>
     *   <li>Builds the CFG for the switch expression result.
     *   <li>Applies assignment conversion (JLS 5.2) to the result, converting it to the type of the
     *       switch expression by boxing, unboxing, widening, or narrowing a constant.
     *   <li>Creates an assignment node for the assignment of the converted result to {@code
     *       switchExprVarTree}.
     *   <li>Adds an unconditional jump to {@link #yieldTargetLC} (the end of the switch expression,
     *       possibly via copies of the finally blocks of try statements that the yield leaves).
     * </ol>
     *
     * @param resultExpression the result of a switch expression; either from a yield or an
     *     expression in a case rule
     */
    /*package-private*/ void buildSwitchExpressionResult(ExpressionTree resultExpression) {
      IdentifierTree switchExprVarUseTree = treeBuilder.buildVariableUse(switchExprVarTree);
      handleArtificialTree(switchExprVarUseTree);

      LocalVariableNode switchExprVarUseNode = new LocalVariableNode(switchExprVarUseTree);
      switchExprVarUseNode.setInSource(false);
      extendWithNode(switchExprVarUseNode);

      // Convert the result to the type of the switch expression, as by boxing `1` in
      // `Object o = switch (x) { default -> 1; };`.
      Node resultExprNode =
          assignConvert(scan(resultExpression, null), switchExprVarUseNode.getType());
      someResultMayBeNull |= mayBeNull(resultExprNode);

      AssignmentTree assign = treeBuilder.buildAssignment(switchExprVarUseTree, resultExpression);
      handleArtificialTree(assign);

      AssignmentNode assignmentNode =
          new AssignmentNode(assign, switchExprVarUseNode, resultExprNode);
      assignmentNode.setInSource(false);
      extendWithNode(assignmentNode);
      // Leave the switch expression.  Within a loop, a switch statement, or a try statement that
      // has a finally block, the yield target differs from the break target.
      assert yieldTargetLC != null : "no target for yield";
      extendWithExtendedNode(new UnconditionalJump(yieldTargetLC.accessLabel()));
    }
  }

  /**
   * Visits a SwitchExpressionTree.
   *
   * @param switchExpressionTree a SwitchExpressionTree, typed as Tree to be backward-compatible
   * @param p parameter
   * @return the result of visiting the switch expression tree
   */
  @Override
  public Node visitSwitchExpression(SwitchExpressionTree switchExpressionTree, Void p) {
    SwitchBuilder oldSwitchBuilder = switchBuilder;
    switchBuilder = new SwitchBuilder(switchExpressionTree);
    Node result = switchBuilder.build();
    switchBuilder = oldSwitchBuilder;
    return result;
  }

  @Override
  public Node visitCase(CaseTree tree, Void p) {
    // This assertion assumes that `case` appears only within a switch statement,
    throw new AssertionError("case visitor is implemented in SwitchBuilder");
  }

  @Override
  public Node visitSynchronized(SynchronizedTree tree, Void p) {
    // see JLS 14.19

    Node synchronizedExpr = scan(tree.getExpression(), p);
    SynchronizedNode synchronizedStartNode =
        new SynchronizedNode(tree, synchronizedExpr, true, env.getTypeUtils());
    extendWithNode(synchronizedStartNode);
    scan(tree.getBlock(), p);
    SynchronizedNode synchronizedEndNode =
        new SynchronizedNode(tree, synchronizedExpr, false, env.getTypeUtils());
    extendWithNode(synchronizedEndNode);

    return null;
  }

  /**
   * Returns the first argument if it is non-null, otherwise returns the second argument. Throws an
   * exception if both arguments are null.
   *
   * @param <A> the type of the arguments
   * @param first a reference
   * @param second a reference
   * @return the first argument that is non-null
   */
  @SuppressWarnings("PMD.AvoidThrowingNullPointerException")
  private static <A> A firstNonNull(A first, A second) {
    if (first != null) {
      return first;
    } else if (second != null) {
      return second;
    } else {
      throw new NullPointerException();
    }
  }

  @Override
  public Node visitTry(TryTree tree, Void p) {
    List<? extends CatchTree> catches = tree.getCatches();
    BlockTree finallyBlock = tree.getFinallyBlock();

    extendWithNode(
        new MarkerNode(
            tree, "start of try statement #" + TreeUtils.treeUids.get(tree), env.getTypeUtils()));

    List<TryCatchFrame.CatchLabel> catchLabels =
        CollectionsP.mapList(
            (CatchTree c) ->
                new TryCatchFrame.CatchLabel(
                    TreeUtils.typeOf(c.getParameter().getType()), new Label()),
            catches);

    // Store return/break/yield/continue labels, just in case we need them for a finally block.
    LabelCell oldReturnTargetLC = returnTargetLC;
    LabelCell oldBreakTargetLC = breakTargetLC;
    LabelCell oldYieldTargetLC = yieldTargetLC;
    Map<Name, Label> oldBreakLabels = breakLabels;
    LabelCell oldContinueTargetLC = continueTargetLC;
    Map<Name, Label> oldContinueLabels = continueLabels;

    Label finallyLabel = null;
    TryFinallyFrame exceptionalFinallyFrame = null;

    if (finallyBlock != null) {
      finallyLabel = new Label();

      exceptionalFinallyFrame = new TryFinallyFrame(types);
      tryStack.pushFrame(exceptionalFinallyFrame);

      returnTargetLC = new LabelCell();

      breakTargetLC = new LabelCell();
      breakLabels = new TryFinallyScopeMap();

      if (yieldTargetLC != null) {
        yieldTargetLC = new LabelCell();
      }

      continueTargetLC = new LabelCell();
      continueLabels = new TryFinallyScopeMap();
    }

    Label doneLabel = new Label();

    tryStack.pushFrame(new TryCatchFrame(types, catchLabels));

    extendWithNode(
        new MarkerNode(
            tree, "start of try block #" + TreeUtils.treeUids.get(tree), env.getTypeUtils()));

    handleTryResourcesAndBlock(tree, p, tree.getResources());

    extendWithNode(
        new MarkerNode(
            tree, "end of try block #" + TreeUtils.treeUids.get(tree), env.getTypeUtils()));

    extendWithExtendedNode(new UnconditionalJump(firstNonNull(finallyLabel, doneLabel)));

    // This pops the try-catch frame
    tryStack.popFrame();

    int catchIndex = 0;
    for (CatchTree c : catches) {
      addLabelForNextNode(catchLabels.get(catchIndex).label());
      TypeMirror catchType = TreeUtils.typeOf(c.getParameter().getType());
      extendWithNode(new CatchMarkerNode(tree, "start", catchType, env.getTypeUtils()));
      scan(c, p);
      extendWithNode(new CatchMarkerNode(tree, "end", catchType, env.getTypeUtils()));

      catchIndex++;
      extendWithExtendedNode(new UnconditionalJump(firstNonNull(finallyLabel, doneLabel)));
    }

    if (finallyLabel != null) {
      handleFinally(
          tree,
          doneLabel,
          finallyLabel,
          exceptionalFinallyFrame,
          () -> scan(finallyBlock, p),
          primaryExceptionTypes -> scan(finallyBlock, p),
          oldReturnTargetLC,
          oldBreakTargetLC,
          oldYieldTargetLC,
          oldBreakLabels,
          oldContinueTargetLC,
          oldContinueLabels);
    }

    addLabelForNextNode(doneLabel);

    return null;
  }

  /**
   * A recursive helper method to handle the resource declarations (if any) in a {@link TryTree} and
   * its main block. If the {@code resources} list is empty, the method scans the main block of the
   * try statement and returns. Otherwise, the first resource declaration in {@code resources} is
   * desugared, following the logic in JLS 14.20.3.1. A resource declaration <i>r</i> is desugared
   * by adding the nodes for <i>r</i> itself to the CFG, followed by a synthetic nested {@code try}
   * block and {@code finally} block. The synthetic {@code try} block contains any remaining
   * resource declarations and the original try block (handled via recursion). The synthetic {@code
   * finally} block contains a call to {@code close} for <i>r</i>, guaranteeing that on every path
   * through the CFG, <i>r</i> is closed.
   *
   * @param tryTree the original try tree (with 0 or more resources) from the AST
   * @param p the value to pass to calls to {@code scan}
   * @param resources the remaining resource declarations to handle
   */
  private void handleTryResourcesAndBlock(TryTree tryTree, Void p, List<? extends Tree> resources) {
    if (resources.isEmpty()) {
      // Either `tryTree` was not a try-with-resources, or this method was called
      // recursively and all the resources have been handled.  Just scan the main try block.
      scan(tryTree.getBlock(), p);
      return;
    }

    // Handle the first resource declaration in the list.  The rest will be handled by a
    // recursive call.
    Tree resourceDeclarationTree = resources.get(0);

    extendWithNode(
        new MarkerNode(
            resourceDeclarationTree,
            "start of try for resource #" + TreeUtils.treeUids.get(resourceDeclarationTree),
            env.getTypeUtils()));

    // Store return/break/yield/continue labels.  Generating a synthetic finally block for closing
    // the resource requires creating fresh return/break/yield/continue labels and then restoring
    // the old labels afterward.
    LabelCell oldReturnTargetLC = returnTargetLC;
    LabelCell oldBreakTargetLC = breakTargetLC;
    LabelCell oldYieldTargetLC = yieldTargetLC;
    Map<Name, Label> oldBreakLabels = breakLabels;
    LabelCell oldContinueTargetLC = continueTargetLC;
    Map<Name, Label> oldContinueLabels = continueLabels;

    // Add nodes for the resource declaration to the CFG.  NOTE: it is critical to add these
    // nodes *before* pushing a TryFinallyFrame for the finally block that will close the
    // resource.  If any exception occurs due to code within the resource declaration, the
    // corresponding variable or field is *not* automatically closed (as it was never
    // assigned a value).
    scan(resourceDeclarationTree, p);

    // Now, set things up for our synthetic finally block that closes the resource.
    Label doneLabel = new Label();
    Label finallyLabel = new Label();

    // An exception that is pending when the synthetic finally block closes the resource is the
    // primary exception.  A primary exception whose type close might throw gets a different copy of
    // the synthetic finally block than one whose type close cannot throw, because only the former
    // copy has an IllegalArgumentException edge (see addSuppressingCloseCallForResource).
    // Whether close might throw the primary exception itself depends on the exceptions that close
    // might throw at run time, which the throws clause that labels the edges of the close call
    // might not cover (see runtimeThrownTypesBoundOfClose).
    List<? extends TypeMirror> throwsClauseOfClose = throwsClauseOfClose(resourceDeclarationTree);
    List<? extends TypeMirror> runtimeThrownTypesOfClose =
        runtimeThrownTypesBoundOfClose(resourceDeclarationTree);
    TryFinallyFrame exceptionalFinallyFrame =
        new TryFinallyFrame(
            types,
            type -> mayThrowSameException(Collections.singleton(type), runtimeThrownTypesOfClose));
    tryStack.pushFrame(exceptionalFinallyFrame);

    returnTargetLC = new LabelCell();

    breakTargetLC = new LabelCell();
    breakLabels = new TryFinallyScopeMap();

    if (yieldTargetLC != null) {
      yieldTargetLC = new LabelCell();
    }

    continueTargetLC = new LabelCell();
    continueLabels = new TryFinallyScopeMap();

    extendWithNode(
        new MarkerNode(
            resourceDeclarationTree,
            "start of try block for resource #" + TreeUtils.treeUids.get(resourceDeclarationTree),
            env.getTypeUtils()));
    // Recursively handle any remaining resource declarations and the main block of the try
    handleTryResourcesAndBlock(tryTree, p, resources.subList(1, resources.size()));
    extendWithNode(
        new MarkerNode(
            resourceDeclarationTree,
            "end of try block for resource #" + TreeUtils.treeUids.get(resourceDeclarationTree),
            env.getTypeUtils()));

    extendWithExtendedNode(new UnconditionalJump(finallyLabel));

    // Generate the finally block that closes the resource.
    handleFinally(
        resourceDeclarationTree,
        doneLabel,
        finallyLabel,
        exceptionalFinallyFrame,
        () ->
            addCloseCallForResource(
                resourceDeclarationTree, throwsClauseOfClose, Collections.emptySet(), p),
        primaryExceptionTypes ->
            addSuppressingCloseCallForResource(
                resourceDeclarationTree,
                primaryExceptionTypes,
                throwsClauseOfClose,
                runtimeThrownTypesOfClose,
                p),
        oldReturnTargetLC,
        oldBreakTargetLC,
        oldYieldTargetLC,
        oldBreakLabels,
        oldContinueTargetLC,
        oldContinueLabels);

    addLabelForNextNode(doneLabel);
  }

  /**
   * Adds a synthetic {@code close} call to the CFG to close some resource variable declared or used
   * in a try-with-resources.
   *
   * @param resourceDeclarationTree a resource declaration, or a variable or field that is a
   *     resource
   * @param throwsClauseOfClose the types in the {@code throws} clause of {@code close}, as a member
   *     of the type of the resource (see {@link #throwsClauseOfClose})
   * @param suppressingExceptionTypes the possible types of an exception that suppresses any
   *     exception that the {@code close} call throws, or the empty set if there is none. If {@code
   *     close} terminates execution (see {@link #implicitCallTerminatesExecution}), these types
   *     label exceptional edges of the call, in addition to the types of the exceptions that the
   *     call might throw (see {@link MethodInvocationNode#getSuppressingExceptionTypes()});
   *     otherwise, they are not used.
   * @param p the value to pass to calls to {@code scan}
   */
  private void addCloseCallForResource(
      Tree resourceDeclarationTree,
      List<? extends TypeMirror> throwsClauseOfClose,
      Set<TypeMirror> suppressingExceptionTypes,
      Void p) {
    Node receiverNode = addCloseReceiver(resourceDeclarationTree, p);
    addCloseCallForResource(
        resourceDeclarationTree, receiverNode, throwsClauseOfClose, suppressingExceptionTypes);
  }

  /**
   * Adds the receiver of a synthetic {@code close} call to the CFG: a use of the resource variable,
   * or the resource expression. Unlike a try-with-resources statement, which evaluates a resource
   * expression only once, the CFG evaluates it again for each {@code close} call.
   *
   * @param resourceDeclarationTree a resource declaration, or a variable or field that is a
   *     resource
   * @param p the value to pass to calls to {@code scan}
   * @return the node for the receiver of {@code close}
   */
  private Node addCloseReceiver(Tree resourceDeclarationTree, Void p) {
    if (resourceDeclarationTree instanceof VariableTree variableTree) {
      Tree receiverTree = treeBuilder.buildVariableUse(variableTree);
      handleArtificialTree(receiverTree);
      Node receiverNode = new LocalVariableNode(receiverTree);
      receiverNode.setInSource(false);
      extendWithNode(receiverNode);
      return receiverNode;
    } else {
      return scan(resourceDeclarationTree, p);
    }
  }

  /**
   * Adds a synthetic {@code close} call on the given receiver to the CFG, as {@link
   * #addCloseCallForResource(Tree, List, Set, Void)} does.
   *
   * @param resourceDeclarationTree a resource declaration, or a variable or field that is a
   *     resource
   * @param receiverNode the receiver of {@code close}, which {@link #addCloseReceiver} returned
   * @param throwsClauseOfClose the types in the {@code throws} clause of {@code close}, as a member
   *     of the type of the resource (see {@link #throwsClauseOfClose})
   * @param suppressingExceptionTypes the possible types of an exception that suppresses any
   *     exception that the {@code close} call throws, or the empty set if there is none
   */
  private void addCloseCallForResource(
      Tree resourceDeclarationTree,
      Node receiverNode,
      List<? extends TypeMirror> throwsClauseOfClose,
      Set<TypeMirror> suppressingExceptionTypes) {
    // The receiver of close() is a use of the resource variable or field.
    Tree receiverTree =
        resourceDeclarationTree instanceof VariableTree
            ? receiverNode.getTree()
            : resourceDeclarationTree;
    if (receiverTree == null) {
      throw new BugInCF("no tree for receiver %s of close", receiverNode);
    }

    MemberSelectTree closeSelect =
        treeBuilder.buildCloseMethodAccess((ExpressionTree) receiverTree);
    handleArtificialTree(closeSelect);

    MethodInvocationTree closeCall = treeBuilder.buildMethodInvocation(closeSelect);
    handleArtificialTree(closeCall);

    // A try-with-resources statement calls close() only if the resource is non-null (JLS
    // 14.20.3.1).  A resource variable is final, so it is non-null if its initializer is.
    boolean resourceMayBeNull = true;
    if (resourceDeclarationTree instanceof VariableTree variableTree
        && variableTree.getInitializer() != null) {
      Set<Node> initializerNodes = treeToCfgNodes.get(variableTree.getInitializer());
      // A MarkerNode, such as the null check of the enclosing instance in `outer.new R()`, does
      // not produce the value of the resource, so ignore it.  If there is no other node, the
      // resource may be null.
      resourceMayBeNull =
          initializerNodes == null
              || initializerNodes.stream().allMatch(n -> n instanceof MarkerNode)
              || initializerNodes.stream()
                  .anyMatch(n -> !(n instanceof MarkerNode) && mayBeNull(n));
    }
    Label afterCloseLabel = new Label();
    if (resourceMayBeNull) {
      LiteralTree nullTree = treeBuilder.buildNullLiteral();
      handleArtificialTree(nullTree);
      BinaryTree nullTestTree =
          treeBuilder.buildBinary(
              types.getPrimitiveType(TypeKind.BOOLEAN),
              Tree.Kind.NOT_EQUAL_TO,
              (ExpressionTree) receiverTree,
              nullTree);
      handleArtificialTree(nullTestTree);

      NullLiteralNode nullNode = new NullLiteralNode(nullTree);
      nullNode.setInSource(false);
      extendWithNode(nullNode);
      NotEqualNode nullTestNode = new NotEqualNode(nullTestTree, receiverNode, nullNode);
      nullTestNode.setInSource(false);
      extendWithNode(nullTestNode);

      Label closeLabel = new Label();
      extendWithExtendedNode(new ConditionalJump(closeLabel, afterCloseLabel));
      addLabelForNextNode(closeLabel);
    }

    // The current path leads to the try statement.  The path of the close() call leads to the
    // resource, which is a child of the try statement.
    TreePath resourcePath = new TreePath(getCurrentPath(), resourceDeclarationTree);
    // The close() call terminates execution if any close() declaration that it might invoke is
    // annotated @TerminatesExecution.  For a resource whose type is an intersection type, javac
    // requires handling every exception that the close() of any of its AutoCloseable components
    // throws, not just those that every close() declaration permits; `throwsClauseOfClose` contains
    // all of them.  The suppressing exception types label edges only if close() terminates
    // execution (see addSuppressingCloseCallForResource).
    extendWithArtificialCall(
        closeCall,
        receiverNode,
        NullReceiver.IMPOSSIBLE,
        throwsClauseOfClose,
        suppressingExceptionTypes,
        resourcePath);

    if (resourceMayBeNull) {
      addLabelForNextNode(afterCloseLabel);
    }
  }

  /** What happens when the receiver of a call that desugars a statement is null. */
  private enum NullReceiver {
    /** The receiver may be null, and then the call throws a {@code NullPointerException}. */
    THROWS,
    /**
     * The receiver is never null, for a reason that its syntax does not show, such as being a final
     * variable whose initializer is never null. For a receiver whose syntax shows that it is never
     * null, such as {@code this}, {@code IMPOSSIBLE} and {@code THROWS} are equivalent.
     */
    IMPOSSIBLE
  }

  /**
   * Extends the CFG with a call that has no arguments and that desugars a statement, such as the
   * call to {@code iterator()} in an enhanced for loop. The call may throw the exceptions of its
   * effective throws clause (see {@link ElementUtils#getThrownTypesOfNoArgumentCall}): if the
   * receiver's type inherits several declarations of the method, then the call may throw only the
   * checked exceptions that every one of them permits, and the call terminates execution if any one
   * of them is annotated {@link TerminatesExecution}.
   *
   * @param call the call
   * @param receiver the receiver of the call
   * @param nullReceiver what happens when the receiver is null. If the receiver is never null, such
   *     as {@code this}, the call does not throw a {@code NullPointerException}, regardless of this
   *     argument.
   * @return the node for the call
   */
  private MethodInvocationNode extendWithArtificialCall(
      MethodInvocationTree call, Node receiver, NullReceiver nullReceiver) {
    // Use the effective throws clause of the call, as a member of the receiver's type.  It can
    // differ from the throws clause of the declaration of the invoked method; see
    // ElementUtils.getThrownTypesOfNoArgumentCall.
    MemberSelectTree select = (MemberSelectTree) call.getMethodSelect();
    List<? extends TypeMirror> thrownTypes =
        ElementUtils.getThrownTypesOfNoArgumentCall(
            TypesUtils.upperBoundForMemberLookup(TreeUtils.typeOf(select.getExpression())),
            select.getIdentifier().toString(),
            env);
    if (thrownTypes == null) {
      thrownTypes = TreeUtils.elementFromUse(call).getThrownTypes();
    }
    return extendWithArtificialCall(
        call, receiver, nullReceiver, thrownTypes, Collections.emptySet(), getCurrentPath());
  }

  /**
   * Extends the CFG with a call that has no arguments and that desugars a statement, such as the
   * call to {@code iterator()} in an enhanced for loop. The call terminates execution if any
   * declaration that it might invoke is annotated {@link TerminatesExecution} (see {@link
   * #implicitCallTerminatesExecution}).
   *
   * @param call the call
   * @param receiver the receiver of the call
   * @param nullReceiver what happens when the receiver is null. If the receiver is never null, such
   *     as {@code this}, the call does not throw a {@code NullPointerException}, regardless of this
   *     argument.
   * @param thrownTypes the checked exceptions that the call might throw. They might differ from the
   *     {@code throws} clause of the declaration of the called method, as for a member of a
   *     parameterized type or a method that the receiver's type inherits from several interfaces.
   * @param suppressingExceptionTypes the possible types of an exception that suppresses any
   *     exception that the call throws, or the empty set if there is none. If the call terminates
   *     execution, these types label exceptional edges of the call, in addition to the types of the
   *     exceptions that the call might throw (see {@link
   *     MethodInvocationNode#getSuppressingExceptionTypes()}); otherwise, they are not used.
   * @param treePath the path to the call
   * @return the node for the call
   */
  private MethodInvocationNode extendWithArtificialCall(
      MethodInvocationTree call,
      Node receiver,
      NullReceiver nullReceiver,
      List<? extends TypeMirror> thrownTypes,
      Set<TypeMirror> suppressingExceptionTypes,
      TreePath treePath) {
    MethodAccessNode accessNode =
        new MethodAccessNode((MemberSelectTree) call.getMethodSelect(), receiver);
    accessNode.setInSource(false);
    extendWithNode(accessNode, nullReceiver == NullReceiver.THROWS && mayBeNull(receiver));
    MethodInvocationNode callNode =
        new MethodInvocationNode(call, accessNode, Collections.emptyList(), treePath);
    callNode.setInSource(false);
    ExecutableElement method = callNode.getTarget().getMethod();
    boolean terminatesExecution =
        implicitCallTerminatesExecution(
            method, ((MemberSelectTree) call.getMethodSelect()).getExpression());
    Set<TypeMirror> extraExceptionTypes =
        terminatesExecution ? suppressingExceptionTypes : Collections.emptySet();
    callNode.setSuppressingExceptionTypes(extraExceptionTypes);
    ExtendedNode extendedNode =
        extendWithInvocationNode(callNode, method, thrownTypes, extraExceptionTypes);
    if (terminatesExecution) {
      extendedNode.setTerminatesExecution(true);
    }
    return callNode;
  }

  /**
   * Adds a synthetic {@code close} call to the CFG, as {@link #addCloseCallForResource} does, for
   * the path on which an exception (the primary exception) reached the synthetic finally block of a
   * try-with-resources statement. On that path, the statement suppresses any exception that {@code
   * close} throws, by calling {@code addSuppressed} on the primary exception, and then it rethrows
   * the primary exception (JLS 14.20.3.1). So every exceptional successor of the {@code close} call
   * is an {@link AddSuppressedMarkerNode}, which models the call to {@code addSuppressed}. That
   * node might throw {@code IllegalArgumentException}, which {@code addSuppressed} throws if {@code
   * close} threw the primary exception itself; otherwise it reaches the rethrow of the primary
   * exception. The node throws {@code IllegalArgumentException} only if some possible type of the
   * primary exception overlaps some type of the exceptions that {@code close} might throw at run
   * time (see {@link #runtimeThrownTypesBoundOfClose}, and the unchecked exception types); the
   * extra types that label edges of the call do not count. Like any method call, the node might
   * also throw {@code Error}.
   *
   * <p>If {@code close} terminates execution, the possible types of the primary exception label
   * exceptional edges of the call, which lead to the rethrow, in addition to the types of the
   * exceptions that {@code close} might throw. So an analysis that ignores some exception types
   * follows those edges, with the exceptional store of the call, whenever it follows the rethrow of
   * the primary exception -- even if it ignores every exception that {@code close} might throw.
   * Otherwise, the analysis would consider the rethrow of the primary exception unreachable. If
   * {@code close} does not terminate execution, the rethrow is reachable from the normal successor
   * of the call, and the call has no such extra edges. Such edges would carry the exceptional store
   * of the call, which lacks the normal postconditions of {@code close}, to the rethrow, even if
   * {@code close} might throw only exceptions that the analysis ignores.
   *
   * <p>The label of each of those edges is not the type of the exception that {@code close} throws:
   * control flows along the edge when {@code close} throws an exception of any type. So the call
   * records these labels (see {@link MethodInvocationNode#getSuppressingExceptionTypes()}). An
   * analysis must not apply, on those edges, a fact that holds only when {@code close} throws an
   * exception of a particular type, such as an exceptional postcondition of {@code close}. The
   * normal successor of the call, if any, is unaffected.
   *
   * <p>If {@code close} terminates execution, the call has no normal successor, but its exceptional
   * successors still reach the rethrow of the primary exception. That models termination by
   * throwing an exception. (If {@code close} terminates execution by exiting the JVM, the primary
   * exception does not propagate, but the CFG conservatively permits it to.)
   *
   * @param resourceDeclarationTree a resource declaration, or a variable or field that is a
   *     resource
   * @param primaryExceptionTypes the possible types of the primary exception; the primary exception
   *     is an instance of one of them
   * @param throwsClauseOfClose the types in the {@code throws} clause of {@code close}, as a member
   *     of the type of the resource (see {@link #throwsClauseOfClose})
   * @param runtimeThrownTypesOfClose a bound on the checked exceptions that {@code close} might
   *     throw at run time (see {@link #runtimeThrownTypesBoundOfClose})
   * @param p the value to pass to calls to {@code scan}
   */
  private void addSuppressingCloseCallForResource(
      Tree resourceDeclarationTree,
      Set<TypeMirror> primaryExceptionTypes,
      List<? extends TypeMirror> throwsClauseOfClose,
      List<? extends TypeMirror> runtimeThrownTypesOfClose,
      Void p) {
    // The statement evaluates a resource expression only once, before the try block, so the
    // statement does not suppress an exception from that evaluation.  The CFG evaluates the
    // expression again for the close call (see addCloseReceiver); an exception from that
    // evaluation goes to the enclosing handlers, not to the suppression handler.
    Node receiverNode = addCloseReceiver(resourceDeclarationTree, p);
    Label suppressedLabel = new Label();
    tryStack.pushFrame(
        new TryCatchFrame(
            types,
            Collections.singletonList(
                new TryCatchFrame.CatchLabel(throwableType, suppressedLabel))));
    addCloseCallForResource(
        resourceDeclarationTree, receiverNode, throwsClauseOfClose, primaryExceptionTypes);
    tryStack.popFrame();
    Label afterSuppressionLabel = new Label();
    extendWithExtendedNode(new UnconditionalJump(afterSuppressionLabel));

    // The catch block calls addSuppressed on the primary exception, which throws
    // IllegalArgumentException if close threw the primary exception itself.  That is possible
    // only if the primary exception has a type that close might throw at run time.
    addLabelForNextNode(suppressedLabel);
    MarkerNode addSuppressedNode =
        new AddSuppressedMarkerNode(
            resourceDeclarationTree,
            "addSuppressed for resource #" + TreeUtils.treeUids.get(resourceDeclarationTree),
            env.getTypeUtils());
    // Like any method, addSuppressed might throw an Error, such as an OutOfMemoryError when it
    // allocates the list of suppressed exceptions.  It throws no other RuntimeException:  the
    // exception that close threw is not null.
    Set<TypeMirror> addSuppressedExceptionTypes = new ArraySet<>(2);
    addSuppressedExceptionTypes.add(errorType);
    if (mayThrowSameException(primaryExceptionTypes, runtimeThrownTypesOfClose)) {
      addSuppressedExceptionTypes.add(illegalArgumentExceptionType);
    }
    extendWithNodeWithExceptions(addSuppressedNode, addSuppressedExceptionTypes);

    addLabelForNextNode(afterSuppressionLabel);
  }

  /**
   * Returns the types in the {@code throws} clause of the {@code close} method of the resource that
   * {@code resourceDeclarationTree} declares or names, as {@link
   * ElementUtils#resolveTryWithResourcesCloseThrownTypes} computes them. The result can differ from
   * the {@code throws} clause of the declaration of {@code close}. For example, if the resource has
   * type {@code R<IOException>} and {@code R<E extends Exception>} declares {@code void close()
   * throws E}, the result is {@code [IOException]}, not {@code [E]}. If the type of the resource
   * inherits {@code void close() throws IOException} and {@code void close() throws SQLException}
   * from two interfaces, the result is empty.
   *
   * <p>If the type of the resource is an intersection type, as for {@code var r = (I & J) o}, then
   * javac's Flow.visitTry resolves {@code close} separately as a member of each bound that is a
   * subtype of {@code AutoCloseable}, and the implicit call might throw the exceptions of each.
   * This method does the same, so if {@code I} and {@code J} declare {@code void close() throws
   * IOException} and {@code void close() throws SQLException}, then the result is {@code
   * [IOException, SQLException]}. A type variable or declared type with the same bounds, such as
   * {@code K extends I, J}, instead inherits a single merged {@code close}, so the result for it is
   * empty.
   *
   * <p>If the resource is a multi-catch parameter, as {@code e} in {@code catch (A | B e)}, then
   * its type is a union type, and javac uses the least upper bound of the alternatives. If that is
   * an intersection type, then the result contains the exceptions of the {@code close} of each
   * bound, as for {@code var r = (I & J) o}.
   *
   * <p>Like javac, the result trusts the type arguments of the resource's type. An override that
   * javac accepts only with an unchecked warning might throw a checked exception that the result
   * does not permit: for example, {@code void close() throws IOException} in {@code class Impl<E
   * extends Exception> implements R<E>} might run for a resource of type {@code R<Other>}, for
   * which the result is {@code [Other]}. The CFG has no edge for such an exception, just as javac
   * requires no handler for it. Labeling the edges with the erased {@code throws} clause instead,
   * such as {@code Exception} for {@code throws E}, would give every resource of type {@code
   * R<IOException>} an edge to each handler for a checked exception.
   *
   * @param resourceDeclarationTree a resource declaration, or a variable or field that is a
   *     resource
   * @return the types in the {@code throws} clause of {@code close}, as a member of the type of the
   *     resource
   */
  private List<? extends TypeMirror> throwsClauseOfClose(Tree resourceDeclarationTree) {
    TypeMirror resourceType = TreeUtils.typeOf(resourceDeclarationTree);
    List<TypeMirror> result =
        ElementUtils.resolveTryWithResourcesCloseThrownTypes(resourceType, env);
    if (result == null) {
      throw new BugInCF("no close method for %s of type %s", resourceDeclarationTree, resourceType);
    }
    return result;
  }

  /**
   * Returns a bound on the checked exceptions that the {@code close} method of the resource that
   * {@code resourceDeclarationTree} declares or names might throw at run time, as {@link
   * ElementUtils#getRuntimeThrownTypesBoundOfNoArgumentCall} computes it. Unlike {@link
   * #throwsClauseOfClose}, which gives the labels of the exceptional edges of the {@code close}
   * call, the result accounts for exceptions that the method that runs might throw even though the
   * substituted {@code throws} clause does not permit them. For example, if the resource has type
   * {@code R<OtherException>}, where {@code R<E extends Exception>} declares {@code void close()
   * throws E}, then {@link #throwsClauseOfClose} is {@code [OtherException]} but the result is
   * {@code [Exception]}, because javac permits, with an unchecked warning, an override that throws
   * another exception. The result is used to decide whether {@code close} might throw the primary
   * exception itself.
   *
   * <p>If the type of the resource is an intersection type, as for {@code var r = (I & J) o}, then
   * the {@code close} method that runs overrides the {@code close} method of each bound, so it can
   * throw only the checked exceptions that all of them permit. So, unlike {@link
   * #throwsClauseOfClose}, the result is the intersection of the bounds' results: if {@code I} and
   * {@code J} declare {@code void close() throws FileNotFoundException} and {@code void close()
   * throws SQLException}, the result is empty. That holds even if {@code J} is not a subtype of
   * {@code AutoCloseable}.
   *
   * @param resourceDeclarationTree a resource declaration, or a variable or field that is a
   *     resource
   * @return a bound on the checked exceptions that {@code close} might throw at run time
   */
  private List<? extends TypeMirror> runtimeThrownTypesBoundOfClose(Tree resourceDeclarationTree) {
    TypeMirror resourceType = TreeUtils.typeOf(resourceDeclarationTree);
    if (resourceType.getKind() == TypeKind.UNION) {
      // Do not use TypesUtils.upperBoundForMemberLookup, which would also replace a type variable
      // such as `K extends I, J` by its intersection bound.
      resourceType = ((Type.UnionClassType) resourceType).getLub();
    }
    List<? extends TypeMirror> bounds =
        resourceType.getKind() == TypeKind.INTERSECTION
            ? ((IntersectionType) resourceType).getBounds()
            : Collections.singletonList(resourceType);
    List<TypeMirror> result = null;
    for (TypeMirror bound : bounds) {
      // javac resolves close() only in the bounds that are subtypes of AutoCloseable, so those
      // give the labels of the edges (see throwsClauseOfClose).  But the close() method that runs
      // also overrides the instance close() method of every other bound, so it obeys that method's
      // throws clause too.  A bound that has no such method does not constrain the result.
      List<TypeMirror> thrownTypes =
          ElementUtils.getRuntimeThrownTypesBoundOfNoArgumentCall(bound, "close", env);
      if (thrownTypes == null) {
        continue;
      }
      if (result == null) {
        result = new ArrayList<>();
        addAllIfAbsent(thrownTypes, result);
      } else {
        List<TypeMirror> intersection = new ArrayList<>();
        for (TypeMirror thrownType : result) {
          if (isSubtypeOfAny(thrownType, thrownTypes)) {
            addAllIfAbsent(Collections.singletonList(thrownType), intersection);
          }
        }
        for (TypeMirror thrownType : thrownTypes) {
          if (isSubtypeOfAny(thrownType, result)) {
            addAllIfAbsent(Collections.singletonList(thrownType), intersection);
          }
        }
        result = intersection;
      }
    }
    if (result == null) {
      throw new BugInCF("no close method for %s of type %s", resourceDeclarationTree, resourceType);
    }
    return result;
  }

  /**
   * Adds to {@code result} each type in {@code toAdd} that is not the same type as a type in {@code
   * result}.
   *
   * @param toAdd the types to add
   * @param result a list of types; side-effected by this method
   */
  private void addAllIfAbsent(List<? extends TypeMirror> toAdd, List<TypeMirror> result) {
    for (TypeMirror t : toAdd) {
      if (result.stream().noneMatch(other -> types.isSameType(other, t))) {
        result.add(t);
      }
    }
  }

  /**
   * Returns true if {@code t} is a subtype of some type in {@code others}.
   *
   * @param t a type
   * @param others types
   * @return true if {@code t} is a subtype of some type in {@code others}
   */
  private boolean isSubtypeOfAny(TypeMirror t, List<? extends TypeMirror> others) {
    for (TypeMirror other : others) {
      if (types.isSubtype(t, other)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the {@code throws} clause {@code thrownTypes}, together with the unchecked
   * exception types, permits a method to throw an instance of one of {@code exceptionTypes}. That
   * is, returns true if some class might be a subtype of both one of {@code exceptionTypes} and a
   * type in {@code thrownTypes} or an unchecked exception type (see {@link
   * #mayHaveCommonSubclass(TypeMirror, TypeMirror)}). This method treats a union type, such as the
   * type of the parameter of {@code catch (IOException | SQLException e)}, as its alternatives.
   *
   * @param exceptionTypes the possible types of an exception
   * @param thrownTypes the types in the {@code throws} clause of a method
   * @return true if {@code thrownTypes} and the unchecked exception types permit a method to throw
   *     an instance of one of {@code exceptionTypes}
   */
  private boolean mayThrowSameException(
      Set<TypeMirror> exceptionTypes, List<? extends TypeMirror> thrownTypes) {
    List<TypeMirror> mayThrow =
        new ArrayList<>(thrownTypes.size() + uncheckedExceptionTypes.size());
    mayThrow.addAll(thrownTypes);
    mayThrow.addAll(uncheckedExceptionTypes);
    List<TypeMirror> alternatives = new ArrayList<>(exceptionTypes.size());
    for (TypeMirror exceptionType : exceptionTypes) {
      // The erasure of a union type is the least upper bound of its alternatives, such as
      // `Exception` for `IOException | SQLException`, which overlaps more types than any
      // alternative does.
      if (exceptionType instanceof UnionType unionType) {
        alternatives.addAll(unionType.getAlternatives());
      } else {
        alternatives.add(exceptionType);
      }
    }
    for (TypeMirror exceptionType : alternatives) {
      for (TypeMirror thrownType : mayThrow) {
        if (mayHaveCommonSubclass(exceptionType, thrownType)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns true if some class might be a subtype of both {@code exceptionType} and {@code
   * thrownType}. A type variable, such as one in a {@code throws} clause, is treated as its upper
   * bound, and an intersection type as its bounds. A single class must be a subtype of every bound
   * of both types. For example, no class is a subtype of both {@code E extends IOException & Tag}
   * and a final class that extends {@code IOException} but does not implement {@code Tag}. Nor is
   * any class a subtype of both {@code Tag<String>} and a final class that implements {@code
   * Tag<Integer>}, or even a non-final one, because a class cannot implement two different
   * parameterizations of the same interface. A final class that implements a raw type, such as
   * {@code Tag}, might be a {@code Tag<String>} by an unchecked conversion. Likewise, a class that
   * implements the raw type of a generic interface {@code Leaf<T> extends Tag<Integer>} might be a
   * {@code Tag<String>}, because the supertypes of a raw type are erased. If a bound is a sealed
   * type, then one of its permitted subclasses must have a common subclass with all the other
   * bounds. That permitted subclass must be a subtype of the sealed type with its type arguments:
   * if the sealed type is {@code Tag<String>}, a permitted subclass that implements {@code
   * Tag<Integer>} is not considered.
   *
   * <p>If either type is itself an intersection type, rather than a type variable whose bound is
   * one, then this method disregards the type arguments of its bounds. Such a type usually comes
   * from a cast, as in {@code throw (IOException & Tag<String>) o}. The cast is unchecked, so at
   * run time {@code o} might be an instance of a class that implements {@code Tag<Integer>}. An
   * intersection type that is inferred, as for {@code throw b ? x : y}, is treated the same way,
   * because the type does not indicate where it came from. For it, the result might be true even
   * though the type arguments conflict.
   *
   * <p>This method assumes that an exception whose type is a type variable satisfies every bound of
   * the variable. That can be false if a method declared {@code throws E} has an override that
   * javac accepts with an unchecked warning and that throws an exception that satisfies only the
   * erasure of {@code E}. Then the result might be false even though the exceptions can be the
   * same.
   *
   * @param exceptionType the type of an exception
   * @param thrownType a type in a {@code throws} clause
   * @return true if some class might be a subtype of both {@code exceptionType} and {@code
   *     thrownType}
   */
  private boolean mayHaveCommonSubclass(TypeMirror exceptionType, TypeMirror thrownType) {
    List<TypeMirror> bounds = new ArrayList<>();
    for (TypeMirror type : List.of(exceptionType, thrownType)) {
      List<TypeMirror> boundsOfType = new ArrayList<>();
      addBounds(type, boundsOfType);
      if (type instanceof IntersectionType) {
        // The type might come from an unchecked cast, which does not check type arguments.
        boundsOfType.replaceAll(types::erasure);
      }
      bounds.addAll(boundsOfType);
    }
    for (int i = 1; i < bounds.size(); i++) {
      if (!mayOverlapEach(bounds.get(i), bounds.subList(0, i))) {
        return false;
      }
    }
    return mayHaveCommonSubclass(bounds, mostSpecificTypes(bounds), new HashSet<>());
  }

  /**
   * Adds {@code type} to {@code result}, replacing a type variable by its upper bound and an
   * intersection type by its bounds.
   *
   * @param type a type
   * @param result the list to add to; side-effected by this method
   */
  private static void addBounds(TypeMirror type, List<TypeMirror> result) {
    if (type instanceof TypeVariable typeVariable) {
      addBounds(typeVariable.getUpperBound(), result);
    } else if (type instanceof IntersectionType intersectionType) {
      for (TypeMirror bound : intersectionType.getBounds()) {
        addBounds(bound, result);
      }
    } else {
      result.add(type);
    }
  }

  /**
   * Returns true if some class might be a subtype of every type in {@code bounds} and every type in
   * {@code current}. This is a helper method for {@link #mayHaveCommonSubclass(TypeMirror,
   * TypeMirror)}. It searches the permitted subclasses of the sealed types in {@code current}.
   *
   * <p>A permitted subclass of a sealed type might be reachable along many paths, as when two
   * sealed interfaces permit the same two interfaces. {@code visited} prevents examining the same
   * types once per path, because the number of paths can be exponential in the depth of the sealed
   * hierarchy. The elements of {@code current} determine the result of a search for given {@code
   * bounds}, because each type in {@code current} is either in {@code bounds} or is the declared
   * type of a permitted subclass. Searches for different {@code bounds} must not share {@code
   * visited}.
   *
   * <p>The number of different sets of types can be exponential in the number of sealed types in
   * {@code bounds}. So, once the search has examined {@link #COMMON_SUBCLASS_SEARCH_BUDGET} sets,
   * it gives up and conservatively returns true.
   *
   * @param bounds the types that the search started with, none of which is a type variable or an
   *     intersection type
   * @param current types that result from {@code bounds} by replacing sealed types by permitted
   *     subclasses and removing each type that is a supertype of another one. Every two types in
   *     {@code bounds} and {@code current} satisfy {@link #mayOverlap}.
   * @param visited the sets of the elements of {@code current} that this search has already
   *     examined; side-effected by this method
   * @return true if some class might be a subtype of every type in {@code bounds} and {@code
   *     current}, or if the search exhausts its budget; false if the elements of {@code current}
   *     are in {@code visited}
   */
  private boolean mayHaveCommonSubclass(
      List<TypeMirror> bounds, List<TypeMirror> current, Set<Set<Element>> visited) {
    if (current.size() == 1) {
      return true;
    }
    Set<Element> elements = new HashSet<>();
    for (TypeMirror type : current) {
      Element element = types.asElement(type);
      if (element != null) {
        elements.add(element);
      }
    }
    if (!visited.add(elements)) {
      // The search stops as soon as it finds a possible common subclass, so these types have none.
      return false;
    }
    if (visited.size() > COMMON_SUBCLASS_SEARCH_BUDGET) {
      // The search is too expensive to complete.  Every caller stops when this returns true.
      return true;
    }
    for (int i = 0; i < current.size(); i++) {
      if (!(types.asElement(current.get(i)) instanceof TypeElement typeElement)
          || !typeElement.getModifiers().contains(Modifier.SEALED)) {
        continue;
      }
      List<? extends TypeMirror> permittedSubclasses = typeElement.getPermittedSubclasses();
      if (permittedSubclasses.isEmpty()) {
        // The permitted subclasses are not known.
        continue;
      }
      // No type in `current` is a subtype of another, so a common subclass is a proper subclass of
      // the sealed type.  Therefore, it is a subtype of one of the permitted subclasses.
      for (TypeMirror permitted : permittedSubclasses) {
        // Do not erase `permitted`.  If it is generic, its erasure has no parameterized supertypes,
        // so mayOverlap would not detect that, for example, no subtype of an interface `Leaf<T>`
        // that extends Tag<Integer> is a subtype of a non-generic class that implements
        // Tag<String>.
        if (mayOverlapEach(permitted, bounds) && mayOverlapEach(permitted, current)) {
          List<TypeMirror> next = new ArrayList<>(current);
          next.set(i, permitted);
          if (mayHaveCommonSubclass(bounds, mostSpecificTypes(next), visited)) {
            return true;
          }
        }
      }
      return false;
    }
    // Every two of the types may overlap, and no sealed type restricts their subclasses.
    return true;
  }

  /**
   * Returns the types in {@code typesToFilter} whose erasure is not a supertype of the erasure of
   * another type in {@code typesToFilter}. If several types have the same erasure, at most one of
   * them is in the result.
   *
   * @param typesToFilter types
   * @return the most specific types in {@code typesToFilter}
   */
  private List<TypeMirror> mostSpecificTypes(List<TypeMirror> typesToFilter) {
    List<TypeMirror> result = new ArrayList<>(typesToFilter.size());
    for (TypeMirror type : typesToFilter) {
      TypeMirror erased = types.erasure(type);
      boolean hasSubtype = false;
      for (TypeMirror other : result) {
        if (types.isSubtype(types.erasure(other), erased)) {
          hasSubtype = true;
          break;
        }
      }
      if (!hasSubtype) {
        result.removeIf(other -> types.isSubtype(erased, types.erasure(other)));
        result.add(type);
      }
    }
    return result;
  }

  /**
   * Returns true if {@link #mayOverlap} is true of {@code type} and each type in {@code others}.
   *
   * @param type a type
   * @param others types
   * @return true if {@code type} may overlap each type in {@code others}
   */
  private boolean mayOverlapEach(TypeMirror type, List<TypeMirror> others) {
    for (TypeMirror other : others) {
      if (!mayOverlap(type, other)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if some class might be a subtype of both {@code a} and {@code b}, disregarding
   * that a sealed type restricts its subclasses.
   *
   * @param a a type that is not a type variable or an intersection type
   * @param b a type that is not a type variable or an intersection type
   * @return true if some class might be a subtype of both {@code a} and {@code b}
   */
  private boolean mayOverlap(TypeMirror a, TypeMirror b) {
    TypeMirror aErased = types.erasure(a);
    TypeMirror bErased = types.erasure(b);
    Element aElement = types.asElement(aErased);
    Element bElement = types.asElement(bErased);
    // A final class that has no type parameters has no subclass other than itself, so the two types
    // have a common subclass only if that class is a subtype of the other type.  Erasure would
    // discard the type arguments of the other type:  a final class that implements Tag<Integer> is
    // not a subtype of Tag<String>.  If those type arguments contain a type variable, which might
    // denote any type, compare the erased types instead.
    if (isFinalClassWithoutTypeParameters(bElement) && !containsTypeVariable(a)) {
      return isSubtypeUnchecked(bErased, a);
    }
    if (isFinalClassWithoutTypeParameters(aElement) && !containsTypeVariable(b)) {
      return isSubtypeUnchecked(aErased, b);
    }
    // A class cannot be a subtype of two different parameterizations of the same generic type
    // (JLS 8.1.5), so no subclass of a class that implements Tag<Integer> implements Tag<String>.
    // Erasure would discard that distinction.
    if (haveConflictingParameterizations(a, b)) {
      return false;
    }
    if (types.isSubtype(aErased, bErased) || types.isSubtype(bErased, aErased)) {
      return true;
    }
    // A class has a single superclass, but a subclass of one type might implement the other type
    // if that is an interface, unless the first type is a final class.
    if (aElement == null || bElement == null) {
      return true;
    }
    return (bElement.getKind().isInterface() && !aElement.getModifiers().contains(Modifier.FINAL))
        || (aElement.getKind().isInterface() && !bElement.getModifiers().contains(Modifier.FINAL));
  }

  /**
   * Returns true if a value of type {@code sub} is assignable to {@code sup}, possibly with an
   * unchecked conversion (JLS 5.1.9). That holds if {@code sub} is a subtype of {@code sup}, or if
   * {@code sub} or one of its supertypes is the raw type that corresponds to {@code sup}. For
   * example, a class that implements the raw type {@code Tag} is assignable to {@code Tag<String>}
   * and to {@code Tag<? extends Number>}. A class that implements {@code Tag<Integer>} is not
   * assignable to {@code Tag<String>}, and a class that implements {@code Tag<String>} is not
   * assignable to {@code Tag<? extends Number>}.
   *
   * @param sub a type
   * @param sup a type
   * @return true if {@code sub} is assignable to {@code sup}, possibly with an unchecked conversion
   */
  private boolean isSubtypeUnchecked(TypeMirror sub, TypeMirror sup) {
    return types.isSubtype(sub, sup)
        || (types.isSubtype(sub, types.erasure(sup)) && hasRawSupertype(sub, types.asElement(sup)));
  }

  /**
   * Returns true if {@code type} or one of its supertypes is the raw type that corresponds to the
   * generic type {@code genericElement}.
   *
   * @param type a type
   * @param genericElement the element of a type, or null; if null, the result is false
   * @return true if {@code type} or one of its supertypes is the raw type of {@code genericElement}
   */
  private boolean hasRawSupertype(TypeMirror type, @Nullable Element genericElement) {
    Set<Element> visited = new HashSet<>();
    List<TypeMirror> worklist = new ArrayList<>();
    worklist.add(type);
    while (!worklist.isEmpty()) {
      TypeMirror t = worklist.remove(worklist.size() - 1);
      if (t.getKind() != TypeKind.DECLARED) {
        continue;
      }
      Element element = types.asElement(t);
      if (element == null || !visited.add(element)) {
        continue;
      }
      if (element.equals(genericElement)) {
        // A class has only one supertype whose element is `genericElement` (JLS 8.1.5).
        return TypesUtils.isRaw(t);
      }
      worklist.addAll(types.directSupertypes(t));
    }
    return false;
  }

  /**
   * Returns true if {@code a} and {@code b} have supertypes that are parameterizations of the same
   * generic type and that prevent {@code a} and {@code b} from having a common subclass. For
   * example, a non-generic class that implements {@code Tag<String>} conflicts with {@code
   * Tag<Integer>} (JLS 8.1.5) and with {@code Tag<? extends Number>}. This method is conservative:
   * if it cannot tell whether two type arguments conflict, as when one is a type variable or both
   * are wildcards, then it assumes that they do not.
   *
   * <p>If both {@code a} and {@code b} are parameterized types, then they do not conflict. A class
   * that implements the raw types of both is assignable to both by unchecked conversions, because
   * the supertypes of a raw type are erased (JLS 4.8). For example, a class that implements the raw
   * type {@code Tag} is assignable to both {@code Tag<String>} and {@code Tag<Integer>}. If only
   * one of them is parameterized, then the raw type does not help: a class cannot inherit both a
   * parameterization of a generic interface and its raw type (JLS 8.1.5).
   *
   * @param a a type
   * @param b a type
   * @return true if {@code a} and {@code b} have conflicting parameterizations of a generic
   *     supertype
   */
  private boolean haveConflictingParameterizations(TypeMirror a, TypeMirror b) {
    if (a.getKind() != TypeKind.DECLARED || b.getKind() != TypeKind.DECLARED) {
      return false;
    }
    if (!((DeclaredType) a).getTypeArguments().isEmpty()
        && !((DeclaredType) b).getTypeArguments().isEmpty()) {
      // A class might implement the raw types of both.
      return false;
    }
    Map<Element, DeclaredType> aSupertypes = parameterizedSupertypes(a);
    if (aSupertypes.isEmpty()) {
      return false;
    }
    for (Map.Entry<Element, DeclaredType> entry : parameterizedSupertypes(b).entrySet()) {
      DeclaredType aSupertype = aSupertypes.get(entry.getKey());
      if (aSupertype == null) {
        continue;
      }
      DeclaredType bSupertype = entry.getValue();
      if (!containsTypeVariableOrWildcard(aSupertype)
          && !containsTypeVariableOrWildcard(bSupertype)) {
        // This also compares the type arguments of enclosing types.
        if (!types.isSameType(aSupertype, bSupertype)) {
          return true;
        }
        continue;
      }
      List<? extends TypeMirror> aArguments = aSupertype.getTypeArguments();
      List<? extends TypeMirror> bArguments = bSupertype.getTypeArguments();
      for (int i = 0; i < aArguments.size(); i++) {
        if (areConflictingTypeArguments(aArguments.get(i), bArguments.get(i))) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns true if {@code a} and {@code b}, which are type arguments for the same type parameter
   * in two captured types, definitely do not denote the same type. That is the case if they are
   * different types that contain no type variable and no wildcard, or if one is such a type and the
   * other is a captured type variable whose bounds exclude that type.
   *
   * @param a a type argument
   * @param b a type argument
   * @return true if {@code a} and {@code b} definitely do not denote the same type
   */
  private boolean areConflictingTypeArguments(TypeMirror a, TypeMirror b) {
    boolean aIsFixed = !containsTypeVariableOrWildcard(a);
    boolean bIsFixed = !containsTypeVariableOrWildcard(b);
    if (aIsFixed && bIsFixed) {
      return !types.isSameType(a, b);
    }
    if (aIsFixed && TypesUtils.isCapturedTypeVariable(b)) {
      return !mayBeWithinBounds(a, (TypeVariable) b);
    }
    if (bIsFixed && TypesUtils.isCapturedTypeVariable(a)) {
      return !mayBeWithinBounds(b, (TypeVariable) a);
    }
    return false;
  }

  /**
   * Returns true if {@code type} might be within the bounds of {@code typeVariable}. Disregards any
   * bound that contains a type variable, which might denote any type.
   *
   * @param type a type that contains no type variable and no wildcard
   * @param typeVariable a type variable
   * @return true if {@code type} might be within the bounds of {@code typeVariable}
   */
  private boolean mayBeWithinBounds(TypeMirror type, TypeVariable typeVariable) {
    List<TypeMirror> upperBounds = new ArrayList<>();
    addBounds(typeVariable.getUpperBound(), upperBounds);
    for (TypeMirror bound : upperBounds) {
      if (!containsTypeVariable(bound) && !types.isSubtype(type, bound)) {
        return false;
      }
    }
    // If the type variable has no lower bound, `lowerBound` is the null type, which is a subtype of
    // every reference type.
    TypeMirror lowerBound = typeVariable.getLowerBound();
    return containsTypeVariable(lowerBound) || types.isSubtype(lowerBound, type);
  }

  /**
   * Returns the parameterized supertypes of the capture of {@code type}, including the capture
   * itself, keyed by the element of the generic type. Because of the capture, a wildcard that is a
   * type argument of {@code type} is represented by a captured type variable.
   *
   * @param type a declared type
   * @return the parameterized supertypes of the capture of {@code type}
   */
  private Map<Element, DeclaredType> parameterizedSupertypes(TypeMirror type) {
    Map<Element, DeclaredType> result = new HashMap<>();
    Set<Element> visited = new HashSet<>();
    List<TypeMirror> worklist = new ArrayList<>();
    worklist.add(types.capture(type));
    while (!worklist.isEmpty()) {
      TypeMirror t = worklist.remove(worklist.size() - 1);
      if (t.getKind() != TypeKind.DECLARED) {
        continue;
      }
      Element element = types.asElement(t);
      if (element == null || !visited.add(element)) {
        continue;
      }
      DeclaredType declaredType = (DeclaredType) t;
      if (!declaredType.getTypeArguments().isEmpty()) {
        result.put(element, declaredType);
      }
      worklist.addAll(types.directSupertypes(t));
    }
    return result;
  }

  /**
   * Returns true if {@code type} contains a type variable or a wildcard, possibly as a type
   * argument or a type argument of an enclosing type.
   *
   * @param type a type
   * @return true if {@code type} contains a type variable or a wildcard
   */
  private static boolean containsTypeVariableOrWildcard(TypeMirror type) {
    switch (type.getKind()) {
      case TYPEVAR, WILDCARD -> {
        return true;
      }
      case ARRAY -> {
        return containsTypeVariableOrWildcard(((ArrayType) type).getComponentType());
      }
      case DECLARED -> {
        DeclaredType declaredType = (DeclaredType) type;
        for (TypeMirror typeArgument : declaredType.getTypeArguments()) {
          if (containsTypeVariableOrWildcard(typeArgument)) {
            return true;
          }
        }
        return containsTypeVariableOrWildcard(declaredType.getEnclosingType());
      }
      default -> {
        return false;
      }
    }
  }

  /**
   * Returns true if {@code element} is a final class that has no type parameters.
   *
   * @param element an element, or null
   * @return true if {@code element} is a final class that has no type parameters
   */
  private static boolean isFinalClassWithoutTypeParameters(@Nullable Element element) {
    return element instanceof TypeElement typeElement
        && typeElement.getKind().isClass()
        && typeElement.getModifiers().contains(Modifier.FINAL)
        && typeElement.getTypeParameters().isEmpty();
  }

  /**
   * Returns true if {@code type} contains a type variable, possibly as a type argument, a bound of
   * a wildcard, or a type argument of an enclosing type.
   *
   * @param type a type
   * @return true if {@code type} contains a type variable
   */
  private static boolean containsTypeVariable(TypeMirror type) {
    switch (type.getKind()) {
      case TYPEVAR -> {
        return true;
      }
      case ARRAY -> {
        return containsTypeVariable(((ArrayType) type).getComponentType());
      }
      case WILDCARD -> {
        WildcardType wildcardType = (WildcardType) type;
        TypeMirror extendsBound = wildcardType.getExtendsBound();
        TypeMirror superBound = wildcardType.getSuperBound();
        return (extendsBound != null && containsTypeVariable(extendsBound))
            || (superBound != null && containsTypeVariable(superBound));
      }
      case DECLARED -> {
        DeclaredType declaredType = (DeclaredType) type;
        for (TypeMirror typeArgument : declaredType.getTypeArguments()) {
          if (containsTypeVariable(typeArgument)) {
            return true;
          }
        }
        return containsTypeVariable(declaredType.getEnclosingType());
      }
      default -> {
        return false;
      }
    }
  }

  /**
   * Shared logic for CFG generation for a finally block. The block might correspond to a {@link
   * TryTree} originally in the source code, or it might be a synthetic finally block used to model
   * closing of a resource due to try-with-resources.
   *
   * @param markerTree a try statement, or a resource declaration of a try-with-resources statement,
   *     to reference when creating {@link MarkerNode}s for the finally block
   * @param doneLabel label for the normal successor of the try block (no exceptions, returns,
   *     breaks, or continues)
   * @param finallyLabel label for the entry of the finally block for the normal case
   * @param exceptionalFinallyFrame the frame that the exceptions of the try block and of the catch
   *     blocks reach; its labels are the entries of the finally-block copies for when the try block
   *     or a catch block throws an exception
   * @param finallyBlockCFGGenerator generates CFG nodes and edges for the finally block, for each
   *     path except the ones on which an exception reaches the finally block
   * @param exceptionalFinallyBlockCFGGenerator generates CFG nodes and edges for the finally block,
   *     for the paths on which an exception reaches the finally block; its argument is the types of
   *     the exceptions that reach the copy of the finally block and that the copy rethrows
   * @param oldReturnTargetLC the return target label cell of the code that encloses the try
   *     statement. This method assigns it to {@link #returnTargetLC} before it generates any copy
   *     of the finally block, and the copy for a return jumps to its label at the end.
   * @param oldBreakTargetLC the break target label cell of the code that encloses the try
   *     statement. This method assigns it to {@link #breakTargetLC} before it generates any copy of
   *     the finally block, and the copy for an unlabeled break jumps to its label at the end.
   * @param oldYieldTargetLC the yield target label cell of the code that encloses the try
   *     statement, or null if the try statement is not within a switch expression. This method
   *     assigns it to {@link #yieldTargetLC} before it generates any copy of the finally block, and
   *     the copy for a yield jumps to its label at the end.
   * @param oldBreakLabels the break labels of the code that encloses the try statement. This method
   *     assigns them to {@link #breakLabels} before it generates any copy of the finally block, and
   *     the copy for a labeled break jumps at the end to the label that this map gives for the
   *     statement's label.
   * @param oldContinueTargetLC the continue target label cell of the code that encloses the try
   *     statement. This method assigns it to {@link #continueTargetLC} before it generates any copy
   *     of the finally block, and the copy for an unlabeled continue jumps to its label at the end.
   * @param oldContinueLabels the continue labels of the code that encloses the try statement. This
   *     method assigns them to {@link #continueLabels} before it generates any copy of the finally
   *     block, and the copy for a labeled continue jumps at the end to the label that this map
   *     gives for the statement's label.
   */
  private void handleFinally(
      Tree markerTree,
      Label doneLabel,
      Label finallyLabel,
      TryFinallyFrame exceptionalFinallyFrame,
      Runnable finallyBlockCFGGenerator,
      Consumer<Set<TypeMirror>> exceptionalFinallyBlockCFGGenerator,
      LabelCell oldReturnTargetLC,
      LabelCell oldBreakTargetLC,
      @Nullable LabelCell oldYieldTargetLC,
      Map<Name, Label> oldBreakLabels,
      LabelCell oldContinueTargetLC,
      Map<Name, Label> oldContinueLabels) {
    tryStack.popFrame();

    // Each return statement in the try block or in a catch block, and each break, continue, or
    // yield statement there whose target is outside the try statement, jumps to one of these
    // labels, either directly or through the copies of the finally blocks of nested try statements
    // (including the synthetic try statements that close the resources of a try-with-resources
    // statement).  Each such label marks the entry of a copy of the finally block, and that copy
    // ends with a jump to the statement's destination outside the try statement.
    LabelCell tryReturnTargetLC = returnTargetLC;
    LabelCell tryBreakTargetLC = breakTargetLC;
    LabelCell tryYieldTargetLC = yieldTargetLC;
    TryFinallyScopeMap tryBreakLabels = (TryFinallyScopeMap) breakLabels;
    LabelCell tryContinueTargetLC = continueTargetLC;
    TryFinallyScopeMap tryContinueLabels = (TryFinallyScopeMap) continueLabels;

    // Reset values before analyzing the finally block.  Every copy of the finally block uses the
    // targets of the code that encloses the try statement, so a jump from the finally block to a
    // target outside the try statement does not run the finally block again.
    returnTargetLC = oldReturnTargetLC;
    breakTargetLC = oldBreakTargetLC;
    yieldTargetLC = oldYieldTargetLC;
    breakLabels = oldBreakLabels;
    continueTargetLC = oldContinueTargetLC;
    continueLabels = oldContinueLabels;

    { // Scan 'finallyBlock' for only 'finallyLabel' (a successful path)
      addLabelForNextNode(finallyLabel);
      extendWithNode(
          new MarkerNode(
              markerTree,
              "start of finally block #" + TreeUtils.treeUids.get(markerTree),
              env.getTypeUtils()));
      finallyBlockCFGGenerator.run();
      extendWithNode(
          new MarkerNode(
              markerTree,
              "end of finally block #" + TreeUtils.treeUids.get(markerTree),
              env.getTypeUtils()));
      extendWithExtendedNode(new UnconditionalJump(doneLabel));
    }

    // `groups` partitions the types of the exceptions that the try block and the catch blocks
    // throw to this finally block (the one that `finallyBlockCFGGenerator` generates), that is,
    // the exceptions that reach `exceptionalFinallyFrame`.  For each group, a finally-block copy
    // starts at the group's copy-entry labels, which exceptions of the group's types jump to when
    // they reach this finally block, and the copy rethrows the group's types after the copy
    // completes normally.
    //
    // For precision, until the EXTRA_EXCEPTIONAL_FINALLY_NODES_BUDGET budget is used up, two types
    // share a finally-block copy if and only if the copy rethrows them to the same places.  The
    // analysis merges the stores of the paths that reach a copy.  Types that go to the same places
    // lose little precision by sharing a copy, because the analysis merges their stores at those
    // places anyway.  Sharing a copy merges the stores before the finally block rather than after
    // it, which loses precision only if a transfer function in the finally block yields more
    // precise results on the separate stores than on their merge.  Types that go to different
    // places get different copies, so that the analysis does not merge stores of paths that never
    // meet.  For example, the Resource Leak Checker would otherwise report a leak when an exception
    // thrown while a resource is open is caught by a catch block that closes the resource, and
    // another exception, thrown after the resource is closed, propagates out of the method.
    //
    // Until the budget is used up, two types also get different copies if the predicate
    // `getCopyDiscriminator()` of `exceptionalFinallyFrame` differs on them, because then the
    // copies themselves have different edges.  Likewise, two types get different copies if the
    // predicate of an enclosing finally block that they reach differs on them.  The enclosing frame
    // gives each type its own label, so it would put the two types in different copies of its own
    // finally block anyway, but if they shared a copy of this finally block, then the store on the
    // edges by which the enclosing copies differ, such as the IllegalArgumentException edge of the
    // synthetic finally block of a try-with-resources statement, would merge in the store of the
    // other type.
    //
    // The number of copies grows exponentially with the depth of the nesting of finally blocks in
    // finally blocks.  To bound that growth, once the copies beyond the first copy for each finally
    // block have contributed EXTRA_EXCEPTIONAL_FINALLY_NODES_BUDGET nodes, the groups that do not
    // yet have a copy share a single copy, which rethrows each of their exceptions -- or two
    // copies, one for each value of the predicate `getCopyDiscriminator()`, if it differs on them.
    // Groups that differ only in the predicate of an enclosing finally block, or only in where the
    // copy rethrows them, then share a copy.  The enclosing finally blocks still give them
    // different copies, but their stores have already merged in the shared copy of this finally
    // block.  That is sound but loses precision.  For example, if an exception that close() of an
    // enclosing try-with-resources statement might throw shares a copy with one that it cannot
    // throw, then the store of the latter reaches the IllegalArgumentException edge of the former's
    // copy of the synthetic finally block, which might cause a false positive warning in a handler
    // for that IllegalArgumentException.
    List<RethrowGroup> groups = new ArrayList<>(rethrowGroups(exceptionalFinallyFrame));
    Predicate<TypeMirror> copyDiscriminator = exceptionalFinallyFrame.getCopyDiscriminator();

    for (int i = 0; i < groups.size(); i++) {
      // Making the previous copies, and the copies of finally blocks nested in them, might have
      // used up the budget.  This merges groups, before finally blocks are created for them.
      if (i < groups.size() - 1
          && extraExceptionalFinallyNodes >= EXTRA_EXCEPTIONAL_FINALLY_NODES_BUDGET) {
        List<RethrowGroup> remainingGroups = groups.subList(i, groups.size());
        // All the types of a group give the same value of the predicate.
        List<RethrowGroup> discriminatorFalse = new ArrayList<>();
        List<RethrowGroup> discriminatorTrue = new ArrayList<>();
        for (RethrowGroup remainingGroup : remainingGroups) {
          TypeMirror someType = remainingGroup.types().iterator().next();
          (copyDiscriminator.test(someType) ? discriminatorTrue : discriminatorFalse)
              .add(remainingGroup);
        }
        remainingGroups.clear();
        for (List<RethrowGroup> toMerge : List.of(discriminatorFalse, discriminatorTrue)) {
          if (!toMerge.isEmpty()) {
            groups.add(RethrowGroup.merge(toMerge));
          }
        }
      }
      RethrowGroup group = groups.get(i);
      boolean isExtraCopy = i > 0;
      int sizeBeforeCopy = nodeList.size();

      for (Label label : group.copyEntryLabels()) {
        addLabelForNextNode(label);
      }
      String exceptionsString = group.types().toString();
      extendWithNode(
          new MarkerNode(
              markerTree,
              "start of finally block for "
                  + exceptionsString
                  + " #"
                  + TreeUtils.treeUids.get(markerTree),
              env.getTypeUtils()));

      exceptionalFinallyBlockCFGGenerator.accept(group.types());

      NodeWithExceptionsHolder throwing =
          extendWithNodeWithExceptions(
              new MarkerNode(
                  markerTree,
                  "end of finally block for "
                      + exceptionsString
                      + " #"
                      + TreeUtils.treeUids.get(markerTree),
                  env.getTypeUtils()),
              group.types());

      throwing.setTerminatesExecution(true);

      if (isExtraCopy) {
        // The inner `handleFinally` already counted the nodes of any extra copy nested in this
        // one, so this counts them again, which is conservative.
        extraExceptionalFinallyNodes += nodeList.size() - sizeBeforeCopy;
      }
    }

    if (tryReturnTargetLC.wasAccessed()) {
      addFinallyCopyForJump(
          markerTree,
          tryReturnTargetLC.peekLabel(),
          "return",
          oldReturnTargetLC.accessLabel(),
          finallyBlockCFGGenerator);
    }

    if (tryBreakTargetLC.wasAccessed()) {
      addFinallyCopyForJump(
          markerTree,
          tryBreakTargetLC.peekLabel(),
          "break",
          oldBreakTargetLC.accessLabel(),
          finallyBlockCFGGenerator);
    }

    if (tryYieldTargetLC != null && tryYieldTargetLC.wasAccessed()) {
      assert oldYieldTargetLC != null : "no target for yield";
      addFinallyCopyForJump(
          markerTree,
          tryYieldTargetLC.peekLabel(),
          "yield",
          oldYieldTargetLC.accessLabel(),
          finallyBlockCFGGenerator);
    }

    for (Map.Entry<Name, Label> nameAndLabel : tryBreakLabels.getAccessedNames().entrySet()) {
      addFinallyCopyForJump(
          markerTree,
          nameAndLabel.getValue(),
          "break label " + nameAndLabel.getKey(),
          oldBreakLabels.get(nameAndLabel.getKey()),
          finallyBlockCFGGenerator);
    }

    if (tryContinueTargetLC.wasAccessed()) {
      addFinallyCopyForJump(
          markerTree,
          tryContinueTargetLC.peekLabel(),
          "continue",
          oldContinueTargetLC.accessLabel(),
          finallyBlockCFGGenerator);
    }

    for (Map.Entry<Name, Label> nameAndLabel : tryContinueLabels.getAccessedNames().entrySet()) {
      addFinallyCopyForJump(
          markerTree,
          nameAndLabel.getValue(),
          "continue label " + nameAndLabel.getKey(),
          oldContinueLabels.get(nameAndLabel.getKey()),
          finallyBlockCFGGenerator);
    }
  }

  /**
   * Adds to the CFG a copy of the given finally block, for the jumps of one kind that leave its try
   * block or a catch block. An example of a kind is the return statements, or the break statements
   * with a given label.
   *
   * @param markerTree tree to reference when creating {@link MarkerNode}s for the copy
   * @param entryLabel the label of the entry of the copy, which is the target of each such jump
   * @param jumpKind the kind of jump, such as "return" or "break label outer", which appears in the
   *     text of the {@link MarkerNode}s
   * @param exitLabel the label that the copy jumps to at its end, which is the destination of each
   *     such jump outside the try statement
   * @param finallyBlockCFGGenerator generates CFG nodes and edges for a finally block
   */
  private void addFinallyCopyForJump(
      Tree markerTree,
      Label entryLabel,
      String jumpKind,
      Label exitLabel,
      Runnable finallyBlockCFGGenerator) {
    addLabelForNextNode(entryLabel);
    extendWithNode(
        new MarkerNode(
            markerTree,
            "start of finally block for " + jumpKind + " #" + TreeUtils.treeUids.get(markerTree),
            env.getTypeUtils()));
    finallyBlockCFGGenerator.run();
    extendWithNode(
        new MarkerNode(
            markerTree,
            "end of finally block for " + jumpKind + " #" + TreeUtils.treeUids.get(markerTree),
            env.getTypeUtils()));
    extendWithExtendedNode(new UnconditionalJump(exitLabel));
  }

  /**
   * Returns the types of the exceptions that reach the given frame, grouped by where a
   * finally-block copy rethrows them. Two types are in the same group if and only if {@link
   * TryStack#possibleLabelsPastFinally} returns the same set of labels for each of them, {@link
   * TryFinallyFrame#getCopyDiscriminator} of {@code frame} returns the same value for each of them,
   * and {@link TryStack#copyDiscriminatorsPastFinally} returns the same values for each of them.
   *
   * @param frame a frame for a finally block, which the CFG builder has popped from the try stack
   * @return the groups, in a deterministic order; the copy-entry label of each type is its label in
   *     {@code frame}. Empty if no exception reaches {@code frame}.
   */
  private Collection<RethrowGroup> rethrowGroups(TryFinallyFrame frame) {
    Map<List<Object>, RethrowGroup> groups = new LinkedHashMap<>();
    for (Map.Entry<TypeMirror, Label> entry : frame.getExceptionLabels().entrySet()) {
      TypeMirror type = entry.getKey();
      List<Object> key =
          List.of(
              tryStack.possibleLabelsPastFinally(type),
              frame.getCopyDiscriminator().test(type),
              tryStack.copyDiscriminatorsPastFinally(type));
      groups.computeIfAbsent(key, k -> new RethrowGroup()).add(type, entry.getValue());
    }
    return groups.values();
  }

  @Override
  public Node visitCatch(CatchTree tree, Void p) {
    scan(tree.getParameter(), p);
    scan(tree.getBlock(), p);
    return null;
  }

  @Override
  public Node visitConditionalExpression(ConditionalExpressionTree tree, Void p) {
    // see JLS 15.25
    TypeMirror exprType = TreeUtils.typeOf(tree);
    if (exprType.getKind() == TypeKind.NULL) {
      // Happens when the 2nd and 3rd operands are both null, e.g.: b ? null : null
      Tree parent = TreePathUtil.getContextForPolyExpression(getCurrentPath());
      if (parent != null) {
        exprType = TreeUtils.typeOf(parent);
        // exprType is null when the condition is non-atomic, e.g.: x.isEmpty() ? null :
        // null
      }
      if (parent == null || exprType == null) {
        exprType = TypesUtils.getObjectTypeMirror(env);
      }
    }
    Label trueStart = new Label();
    Label falseStart = new Label();
    Label merge = new Label();

    // create a synthetic variable for the value of the conditional expression
    VariableTree condExprVarTree =
        treeBuilder.buildVariableDecl(
            exprType,
            uniqueName("condExpr"),
            TreePathUtil.findNearestEnclosingElement(getCurrentPath()),
            null);
    handleArtificialTree(condExprVarTree);
    VariableDeclarationNode condExprVarNode = new VariableDeclarationNode(condExprVarTree);
    condExprVarNode.setInSource(false);
    extendWithNode(condExprVarNode);

    Node condition = unbox(scan(tree.getCondition(), p));
    ConditionalJump cjump = new ConditionalJump(trueStart, falseStart);
    extendWithExtendedNode(cjump);

    addLabelForNextNode(trueStart);
    ExpressionTree trueExprTree = tree.getTrueExpression();
    Node trueExprNode = scan(trueExprTree, p);
    trueExprNode = conditionalExprPromotion(trueExprNode, exprType);
    extendWithAssignmentForConditionalExpr(condExprVarTree, trueExprTree, trueExprNode);
    extendWithExtendedNode(new UnconditionalJump(merge));

    addLabelForNextNode(falseStart);
    ExpressionTree falseExprTree = tree.getFalseExpression();
    Node falseExprNode = scan(falseExprTree, p);
    falseExprNode = conditionalExprPromotion(falseExprNode, exprType);
    extendWithAssignmentForConditionalExpr(condExprVarTree, falseExprTree, falseExprNode);
    extendWithExtendedNode(new UnconditionalJump(merge));

    addLabelForNextNode(merge);
    VarUseNode treeAndLocalVarNode = buildVarUseNode(condExprVarTree);
    Node node =
        new TernaryExpressionNode(
            tree, condition, trueExprNode, falseExprNode, treeAndLocalVarNode.node());
    extendWithNode(node);

    return node;
  }

  /**
   * Extends the CFG with an assignment for either the true or false case of a conditional
   * expression, assigning the value of the expression for the case to the synthetic variable for
   * the conditional expression.
   *
   * @param condExprVarTree tree for synthetic variable for conditional expression
   * @param caseExprTree expression tree for the case
   * @param caseExprNode node for the case
   */
  private void extendWithAssignmentForConditionalExpr(
      VariableTree condExprVarTree, ExpressionTree caseExprTree, Node caseExprNode) {
    VarUseNode treeAndLocalVarNode = buildVarUseNode(condExprVarTree);

    AssignmentTree assign = treeBuilder.buildAssignment(treeAndLocalVarNode.tree(), caseExprTree);
    handleArtificialTree(assign);

    // Build a "synthetic" assignment node, allowing special handling in transfer functions
    AssignmentNode assignmentNode =
        new AssignmentNode(assign, treeAndLocalVarNode.node(), caseExprNode, true);
    assignmentNode.setInSource(false);
    extendWithNode(assignmentNode);
  }

  /**
   * A use of a variable: a synthetic {@link IdentifierTree} and the {@link LocalVariableNode} for
   * it.
   *
   * @param tree the synthetic {@link IdentifierTree} for the use
   * @param node the {@link LocalVariableNode} representing the use
   */
  private record VarUseNode(IdentifierTree tree, LocalVariableNode node) {}

  /**
   * Builds an {@link IdentifierTree} and a {@link LocalVariableNode} to represent a use of some
   * variable. Does not add the node to the CFG.
   *
   * @param varTree tree for the variable
   * @return the synthetic {@link IdentifierTree} for the use, and the {@link LocalVariableNode}
   *     representing the use
   */
  private VarUseNode buildVarUseNode(VariableTree varTree) {
    IdentifierTree condExprVarUseTree = treeBuilder.buildVariableUse(varTree);
    handleArtificialTree(condExprVarUseTree);
    LocalVariableNode condExprVarUseNode = new LocalVariableNode(condExprVarUseTree);
    condExprVarUseNode.setInSource(false);
    // Do not actually add the node to the CFG.
    return new VarUseNode(condExprVarUseTree, condExprVarUseNode);
  }

  @Override
  public Node visitIf(IfTree tree, Void p) {
    // all necessary labels
    Label thenEntry = new Label();
    Label elseEntry = new Label();
    Label endIf = new Label();

    // basic block for the condition
    unbox(scan(tree.getCondition(), p));

    ConditionalJump cjump = new ConditionalJump(thenEntry, elseEntry);
    extendWithExtendedNode(cjump);

    // then branch
    addLabelForNextNode(thenEntry);
    StatementTree thenStatement = tree.getThenStatement();
    scan(thenStatement, p);
    extendWithExtendedNode(new UnconditionalJump(endIf));

    // else branch
    addLabelForNextNode(elseEntry);
    StatementTree elseStatement = tree.getElseStatement();
    if (elseStatement != null) {
      scan(elseStatement, p);
    }

    // label the end of the if statement
    addLabelForNextNode(endIf);

    return null;
  }

  @Override
  public Node visitExpressionStatement(ExpressionStatementTree tree, Void p) {
    ExpressionTree exprTree = tree.getExpression();
    scan(exprTree, p);
    extendWithNode(new ExpressionStatementNode(exprTree));
    return null;
  }

  @Override
  public Node visitBreak(BreakTree tree, Void p) {
    Name label = tree.getLabel();
    if (label == null) {
      assert breakTargetLC != null : "no target for break statement";

      extendWithExtendedNode(new UnconditionalJump(breakTargetLC.accessLabel()));
    } else {
      assert breakLabels.containsKey(label);

      extendWithExtendedNode(new UnconditionalJump(breakLabels.get(label)));
    }

    return null;
  }

  @Override
  public Node visitContinue(ContinueTree tree, Void p) {
    Name label = tree.getLabel();
    UnconditionalJump uj;
    if (label == null) {
      assert continueTargetLC != null : "no target for continue statement";
      uj = new UnconditionalJump(continueTargetLC.accessLabel());
    } else {
      assert continueLabels.containsKey(label);
      uj = new UnconditionalJump(continueLabels.get(label));
    }

    extendWithExtendedNode(uj);
    return null;
  }

  @Override
  public Node visitReturn(ReturnTree tree, Void p) {
    ExpressionTree ret = tree.getExpression();
    // TODO: also have a return-node if nothing is returned
    ReturnNode result = null;
    if (ret != null) {
      Node node = scan(ret, p);
      result = new ReturnNode(tree, node, env.getTypeUtils());
      returnNodes.add(result);
      extendWithNode(result);
    }

    extendWithExtendedNode(new UnconditionalJump(this.returnTargetLC.accessLabel()));

    return result;
  }

  @Override
  public Node visitThrow(ThrowTree tree, Void p) {
    Node expression = scan(tree.getExpression(), p);
    TypeMirror exception = expression.getType();
    if (exception.getKind() == TypeKind.NULL) {
      // `throw null` throws a NullPointerException (JLS 14.18).  The null type must not reach
      // TryCatchFrame.possibleLabels, which requires a declared type or a type variable.
      exception = nullPointerExceptionType;
    }
    ThrowNode throwsNode = new ThrowNode(tree, expression, env.getTypeUtils());
    NodeWithExceptionsHolder exNode = extendWithNodeWithException(throwsNode, exception);
    exNode.setTerminatesExecution(true);
    return throwsNode;
  }

  @Override
  public Node visitAssert(AssertTree tree, Void p) {

    // see JLS 14.10

    // If assertions are enabled, then we can just translate the assertion into CFG nodes.
    if (assumeAssertionsEnabled || assumeAssertionsEnabledFor(tree)) {
      translateAssertWithAssertionsEnabled(tree);
      return null;
    }

    // If assertions are disabled, then don't produce any CFG nodes.
    if (assumeAssertionsDisabled) {
      return null;
    }

    // Otherwise, we don't know if assertions are enabled, so we use a
    // variable "ea" and case-split on it. One branch does execute the
    // assertion, while the other assumes assertions are disabled.
    VariableTree ea = getAssertionsEnabledVariable();

    // all necessary labels
    Label assertionEnabled = new Label();
    Label assertionDisabled = new Label();

    extendWithNode(new LocalVariableNode(ea));
    extendWithExtendedNode(new ConditionalJump(assertionEnabled, assertionDisabled));

    // 'then' branch (i.e. check the assertion)
    addLabelForNextNode(assertionEnabled);

    translateAssertWithAssertionsEnabled(tree);

    // 'else' branch
    addLabelForNextNode(assertionDisabled);

    return null;
  }

  /**
   * Returns true if assertions should be assumed to be executed for a given {@link AssertTree}.
   * False by default.
   *
   * @param tree an assert tree
   * @return true if assertions should be assumed to be executed for {@code tree}
   */
  protected boolean assumeAssertionsEnabledFor(AssertTree tree) {
    return false;
  }

  /** The {@link VariableTree} that indicates whether assertions are enabled or not. */
  protected VariableTree ea = null;

  /**
   * Returns a synthetic {@link VariableTree} that indicates whether assertions are enabled or not.
   *
   * @return a synthetic variable that indicates whether assertions are enabled or not
   */
  protected VariableTree getAssertionsEnabledVariable() {
    if (ea == null) {
      String name = uniqueName("assertionsEnabled");
      Element owner = TreePathUtil.findNearestEnclosingElement(getCurrentPath());
      ExpressionTree initializer = null;
      ea =
          treeBuilder.buildVariableDecl(
              types.getPrimitiveType(TypeKind.BOOLEAN), name, owner, initializer);
      handleArtificialTree(ea);
    }
    return ea;
  }

  /**
   * Translates an assertion statement to the correct CFG nodes. The translation assumes that
   * assertions are enabled (or the assertion contains "@AssumeAssertion" in its message).
   *
   * @param tree an assertion
   */
  protected void translateAssertWithAssertionsEnabled(AssertTree tree) {

    // all necessary labels
    Label assertEnd = new Label();
    Label elseEntry = new Label();

    // basic block for the condition
    Node condition = unbox(scan(tree.getCondition(), null));
    ConditionalJump cjump = new ConditionalJump(assertEnd, elseEntry);
    extendWithExtendedNode(cjump);

    // else branch
    Node detail = null;
    addLabelForNextNode(elseEntry);
    if (tree.getDetail() != null) {
      detail = scan(tree.getDetail(), null);
    }
    AssertionErrorNode assertNode =
        new AssertionErrorNode(tree, condition, detail, assertionErrorType);
    extendWithNode(assertNode);
    NodeWithExceptionsHolder exNode =
        extendWithNodeWithException(
            new ThrowNode(null, assertNode, env.getTypeUtils()), assertionErrorType);
    exNode.setTerminatesExecution(true);

    // then branch (nothing happens)
    addLabelForNextNode(assertEnd);
  }

  /**
   * Translates a method marked as {@link AssertMethod} into CFG nodes corresponding to an {@code
   * assert} statement.
   *
   * <p>If {@code tree} is in {@link #invocationsWithNullableReceiver}, then on the path on which
   * the assertion fails, the call might throw a {@code NullPointerException} instead of invoking
   * the method. (On the other path, the call's method access throws it.) Like the {@code
   * AssertionError} on that path, this {@code NullPointerException} is thrown before any argument
   * that follows the condition is evaluated, though at run time the call evaluates every argument
   * first. Modeling that would require evaluating the later arguments on both paths, or branching
   * after them, which would lose the refinement from the condition.
   *
   * @param tree the method invocation tree for a method marked as {@link AssertMethod}
   * @param assertMethodTuple the assert method tuple for the method
   * @param condition the boolean expression node for the argument that the method tests
   */
  protected void treatMethodAsAssert(
      MethodInvocationTree tree, AssertMethodTuple assertMethodTuple, Node condition) {
    boolean nullReceiverThrows = invocationsWithNullableReceiver.contains(tree);

    // all necessary labels
    Label thenLabel = new Label();
    Label elseLabel = new Label();
    ConditionalJump cjump = new ConditionalJump(thenLabel, elseLabel);
    extendWithExtendedNode(cjump);

    addLabelForNextNode(assertMethodTuple.isAssertFalse ? thenLabel : elseLabel);
    AssertionErrorNode assertNode =
        new AssertionErrorNode(tree, condition, null, assertMethodTuple.exceptionType);
    extendWithNode(assertNode, nullReceiverThrows);
    NodeWithExceptionsHolder exNode =
        extendWithNodeWithException(
            new ThrowNode(null, assertNode, env.getTypeUtils()), assertMethodTuple.exceptionType);
    exNode.setTerminatesExecution(true);

    addLabelForNextNode(assertMethodTuple.isAssertFalse ? elseLabel : thenLabel);
  }

  @Override
  public MethodInvocationNode visitMethodInvocation(MethodInvocationTree tree, Void p) {

    // see JLS 15.12.4

    // First, compute the receiver, if any (15.12.4.1).
    // Second, evaluate the actual arguments, left to right and possibly some arguments are
    // stored into an array for varargs calls (15.12.4.2).
    // Third, test the receiver, if any, for nullness (15.12.4.4).
    // Fourth, convert the arguments to the type of the formal parameters (15.12.4.5).
    // Fifth, if the method is synchronized, lock the receiving object or class (15.12.4.5).
    ExecutableElement method = TreeUtils.elementFromUse(tree);
    if (method == null) {
      // The method wasn't found, e.g. because of a compilation error.
      return null;
    }

    ExpressionTree methodSelect = tree.getMethodSelect();
    assert TreeUtils.isMethodAccess(methodSelect)
        : "Expected a method access, but got: " + methodSelect;

    List<? extends ExpressionTree> actualExprs = tree.getArguments();

    // The receiver is evaluated before the arguments.
    Node receiver = getReceiver(methodSelect);

    MethodAccessNode target = new MethodAccessNode(methodSelect, method, receiver);
    boolean nullReceiverThrows = accessMayThrowNullPointerException(method, receiver);
    // A qualified superclass constructor invocation such as `outer.super(...)` throws the
    // NullPointerException for a null `outer` before it evaluates the arguments (JLS 8.8.7.1).
    boolean receiverTestedFirst = TreeUtils.isSuperConstructorCall(tree);
    if (receiverTestedFirst) {
      extendWithNode(target, nullReceiverThrows);
    } else if (nullReceiverThrows) {
      invocationsWithNullableReceiver.add(tree);
    }

    List<Node> arguments;
    if (TreeUtils.isEnumSuperCall(tree)) {
      // Don't convert arguments for enum super calls.  The AST contains no actual arguments,
      // while the method element expects two arguments, leading to an exception in
      // convertCallArguments.
      // Since no actual arguments are present in the AST that is being checked, it shouldn't
      // cause any harm to omit the conversions.
      // See also BaseTypeVisitor.visitMethodInvocation and QualifierPolymorphism.annotate.
      arguments = Collections.emptyList();
    } else {
      // For an AssertMethod, the path on which the assertion fails does not reach `target`, so
      // treatMethodAsAssert gives that path its own NullPointerException edge for a null receiver.
      arguments = convertCallArguments(tree, method, TreeUtils.typeFromUse(tree), actualExprs);
    }

    if (!receiverTestedFirst) {
      // Look up the method to invoke, which tests the receiver for nullness after the arguments
      // are evaluated.  The NullPointerException for a null receiver is thrown here rather than by
      // the MethodInvocationNode, so its exceptional store is the one before the call, without any
      // postcondition of the method, which never ran.
      extendWithNode(target, nullReceiverThrows);
    }

    // TODO: lock the receiver for synchronized methods

    MethodInvocationNode node = new MethodInvocationNode(tree, target, arguments, getCurrentPath());

    extendWithMethodInvocationNode(node);
    return node;
  }

  /**
   * Extends the CFG with the given MethodInvocationNode, accounting for potential exceptions thrown
   * by the invocation. If the invoked method (the method of {@code node}'s target) is annotated
   * {@link TerminatesExecution}, the invocation terminates execution.
   *
   * @param node an invocation
   */
  private void extendWithMethodInvocationNode(MethodInvocationNode node) {
    ExecutableElement method = node.getTarget().getMethod();
    extendWithInvocationNode(node, method, method.getThrownTypes(), Collections.emptySet());
  }

  /**
   * Returns true if the given no-argument call that the CFG inserts terminates execution: that is,
   * if its method or any other declaration that {@link ElementUtils#mostSpecificNoArgumentMethods}
   * returns for it is annotated {@link TerminatesExecution}. Every method that the call dispatches
   * to at run time overrides each of those declarations, so it obeys the specification of each of
   * them.
   *
   * @param method the method that the invocation invokes
   * @param receiverTree the receiver of the invocation
   * @return true if the invocation terminates execution
   */
  private boolean implicitCallTerminatesExecution(
      ExecutableElement method, ExpressionTree receiverTree) {
    if (annotationProvider.getDeclAnnotation(method, TerminatesExecution.class) != null) {
      return true;
    }
    for (ExecutableElement declaration :
        ElementUtils.mostSpecificNoArgumentMethods(
            TreeUtils.typeOf(receiverTree), method.getSimpleName().toString(), env)) {
      if (annotationProvider.getDeclAnnotation(declaration, TerminatesExecution.class) != null) {
        return true;
      }
    }
    return false;
  }

  /**
   * Extends the CFG with the given node, which invokes the given method or constructor, accounting
   * for potential exceptions thrown by the invocation. If {@code executable} is annotated {@link
   * TerminatesExecution}, the invocation terminates execution.
   *
   * @param node a method invocation or object creation
   * @param executable the method or constructor that {@code node} invokes
   * @param thrownTypes the checked exceptions that the invocation might throw. They might differ
   *     from the {@code throws} clause of {@code executable}'s declaration, as for a member of a
   *     parameterized type or a method that the receiver's type inherits from several interfaces.
   * @param extraExceptionTypes types that label exceptional edges of {@code node}, in addition to
   *     the types of the exceptions that the invocation might throw
   * @return the extended node that contains {@code node}
   */
  private ExtendedNode extendWithInvocationNode(
      Node node,
      ExecutableElement executable,
      List<? extends TypeMirror> thrownTypes,
      Set<TypeMirror> extraExceptionTypes) {
    Set<TypeMirror> thrownSet =
        ArraySet.newArraySetOrLinkedHashSet(
            thrownTypes.size() + uncheckedExceptionTypes.size() + extraExceptionTypes.size());
    // Add exceptions explicitly mentioned in the throws clause.
    thrownSet.addAll(thrownTypes);
    // Add types to account for unchecked exceptions
    thrownSet.addAll(uncheckedExceptionTypes);
    // Add the extra types that label exceptional edges.
    thrownSet.addAll(extraExceptionTypes);

    ExtendedNode extendedNode = extendWithNodeWithExceptions(node, thrownSet);
    if (annotationProvider.getDeclAnnotation(executable, TerminatesExecution.class) != null) {
      extendedNode.setTerminatesExecution(true);
    }
    return extendedNode;
  }

  @Override
  public Node visitNewClass(NewClassTree tree, Void p) {
    // see JLS 15.9

    DeclaredType classType = (DeclaredType) TreeUtils.typeOf(tree);
    TypeMirror enclosingType = classType.getEnclosingType();
    Tree enclosingExpr = tree.getEnclosingExpression();
    Node enclosingExprNode;
    if (enclosingExpr != null) {
      enclosingExprNode = scan(enclosingExpr, p);
      // A qualified class instance creation, such as `outer.new Inner(x = "ready")`, throws a
      // NullPointerException if the qualifying expression is null (JLS 15.9.4).  It throws that
      // exception before it evaluates the arguments, so the edge for it leaves a marker node that
      // precedes the arguments:  a handler that the edge reaches does not see the effects of the
      // arguments, such as the assignment to `x`.  The marker node has no tree, because it does not
      // represent the value of the class instance creation, which is never null.
      if (mayBeNull(enclosingExprNode)) {
        extendWithNodeWithException(
            new MarkerNode(
                null,
                "null check of the enclosing instance #" + TreeUtils.treeUids.get(tree),
                env.getTypeUtils()),
            nullPointerExceptionType);
      }
    } else if (enclosingType.getKind() == TypeKind.DECLARED) {
      // This is an inner class (instance nested class).
      // As there is no explicit enclosing expression, create a node for the implicit this
      // argument.
      enclosingExprNode = new ImplicitThisNode(enclosingType);
      extendWithNode(enclosingExprNode);
    } else {
      // For static nested classes, the kind would be Typekind.None.

      enclosingExprNode = null;
    }

    // Convert constructor arguments
    ExecutableElement constructor = TreeUtils.elementFromUse(tree);

    List<? extends ExpressionTree> actualExprs = tree.getArguments();

    List<Node> arguments =
        convertCallArguments(tree, constructor, TreeUtils.typeFromUse(tree), actualExprs);

    // TODO: for anonymous classes, don't use the identifier alone.
    // See https://github.com/typetools/checker-framework/issues/890 .
    Node constructorNode = scan(tree.getIdentifier(), p);

    // Handle anonymous classes in visitClass.
    // Note that getClassBody() and therefore classbody can be null.
    ClassDeclarationNode classbody = (ClassDeclarationNode) scan(tree.getClassBody(), p);

    Node node =
        new ObjectCreationNode(tree, enclosingExprNode, constructorNode, arguments, classbody);
    extendWithInvocationNode(
        node, constructor, constructor.getThrownTypes(), Collections.emptySet());

    return node;
  }

  @Override
  public Node visitNewArray(NewArrayTree tree, Void p) {
    // see JLS 15.10

    ArrayType type = (ArrayType) TreeUtils.typeOf(tree);
    TypeMirror elemType = type.getComponentType();

    List<? extends ExpressionTree> dimensions = tree.getDimensions();
    List<? extends ExpressionTree> initializers = tree.getInitializers();
    assert dimensions != null;

    List<Node> dimensionNodes =
        CollectionsP.mapList(dim -> unaryNumericPromotion(scan(dim, p)), dimensions);

    List<Node> initializerNodes;
    if (initializers == null) {
      initializerNodes = Collections.emptyList();
    } else {
      initializerNodes =
          CollectionsP.mapList(init -> assignConvert(scan(init, p), elemType), initializers);
    }

    Node node = new ArrayCreationNode(tree, type, dimensionNodes, initializerNodes);

    extendWithNodeWithExceptions(node, newArrayExceptionTypes);
    return node;
  }

  @Override
  public Node visitLambdaExpression(LambdaExpressionTree tree, Void p) {
    declaredLambdas.add(tree);
    Node node = new FunctionalInterfaceNode(tree);
    extendWithNode(node);
    return node;
  }

  /**
   * Maps a {@code Tree} to its directly enclosing {@code ParenthesizedTree} if one exists.
   *
   * <p>This map is used by {@link CFGTranslationPhaseOne#addToLookupMap(Node)} to associate a
   * {@code ParenthesizedTree} with the dataflow {@code Node} that was used during inference. This
   * map is necessary because dataflow does not create a {@code Node} for a {@code
   * ParenthesizedTree}.
   */
  private final Map<Tree, ParenthesizedTree> parenMapping = new HashMap<>();

  @Override
  public Node visitParenthesized(ParenthesizedTree tree, Void p) {
    parenMapping.put(tree.getExpression(), tree);
    return scan(tree.getExpression(), p);
  }

  @Override
  public Node visitAssignment(AssignmentTree tree, Void p) {

    // see JLS 15.26.1

    AssignmentNode assignmentNode;
    ExpressionTree variable = tree.getVariable();
    TypeMirror varType = TreeUtils.typeOf(variable);

    // case 1: lhs is field access
    if (TreeUtils.isFieldAccess(variable)) {
      // visit receiver
      Node receiver = getReceiver(variable);

      // visit expression
      Node expression = scan(tree.getExpression(), p);
      expression = assignConvert(expression, varType);

      // visit field access (throws null-pointer exception)
      FieldAccessNode target = new FieldAccessNode(variable, receiver);
      target.setLValue();

      Element element = TreeUtils.elementFromUse(variable);
      extendWithNode(target, accessMayThrowNullPointerException(element, receiver));

      // add assignment node
      assignmentNode = new AssignmentNode(tree, target, expression);
      extendWithNode(assignmentNode);
    }

    // case 2: lhs is not a field access
    else {
      Node target = scan(variable, p);
      target.setLValue();

      assignmentNode = translateAssignment(tree, target, tree.getExpression());
    }

    return assignmentNode;
  }

  /**
   * Translates an assignment.
   *
   * @param tree the assignment or variable declaration tree
   * @param target the target of the assignment
   * @param rhs the right-hand side of the assignment, which is not yet scanned
   * @return the node for the assignment
   */
  protected AssignmentNode translateAssignment(Tree tree, Node target, ExpressionTree rhs) {
    Node expression = scan(rhs, null);
    return translateAssignment(tree, target, expression);
  }

  /**
   * Translates an assignment where the RHS has already been scanned.
   *
   * @param tree the assignment or variable declaration tree
   * @param target the target of the assignment
   * @param expression the node for the right-hand side, which has already been scanned
   * @return the node for the assignment
   */
  protected AssignmentNode translateAssignment(Tree tree, Node target, Node expression) {
    assert tree instanceof AssignmentTree || tree instanceof VariableTree;
    target.setLValue();
    expression = assignConvert(expression, target.getType());
    AssignmentNode assignmentNode = new AssignmentNode(tree, target, expression);
    extendWithNode(assignmentNode);
    return assignmentNode;
  }

  /**
   * Note 1: Requires {@code tree} to be a field or method access tree.
   *
   * <p>Note 2: Visits the receiver and adds all necessary blocks to the CFG.
   *
   * @param tree the field or method access tree containing the receiver: one of
   *     MethodInvocationTree, AssignmentTree, or IdentifierTree
   * @return the receiver of the field or method access
   */
  private Node getReceiver(ExpressionTree tree) {
    assert TreeUtils.isFieldAccess(tree) || TreeUtils.isMethodAccess(tree);
    if (tree instanceof MemberSelectTree mtree) {
      // `tree` has an explicit receiver.
      return scan(mtree.getExpression(), null);
    } else {
      // `tree` lacks an explicit receiver.
      Element ele = TreeUtils.elementFromUse(tree);
      TypeElement declaringClass = ElementUtils.enclosingTypeElement(ele);
      TypeMirror typeOfDeclaringClass = ElementUtils.getType(declaringClass);
      if (ElementUtils.isStatic(ele)) {
        ClassNameNode node = new ClassNameNode(typeOfDeclaringClass, declaringClass);
        extendWithClassNameNode(node);
        return node;
      } else {
        ClassTree classTree = TreePathUtil.enclosingClass(getCurrentPath());
        TypeElement classEle = TreeUtils.elementFromDeclaration(classTree);

        // An implicit receiver is the first enclosing type that is a subtype of the type where the
        // element is declared.
        while (!TypesUtils.isErasedSubtype(classEle.asType(), typeOfDeclaringClass, types)) {
          Element enclosing = classEle.getEnclosingElement();
          while (!(enclosing instanceof TypeElement)) {
            enclosing = enclosing.getEnclosingElement();
          }
          classEle = (TypeElement) enclosing;
        }
        Node node = new ImplicitThisNode(classEle.asType());
        extendWithNode(node);
        return node;
      }
    }
  }

  /**
   * Maps an operation with assignment to the corresponding operation without assignment.
   *
   * @param kind a Tree.Kind representing an operation with assignment
   * @return the Tree.Kind for the same operation without assignment
   */
  protected Tree.Kind withoutAssignment(Tree.Kind kind) {
    return switch (kind) {
      case DIVIDE_ASSIGNMENT -> Tree.Kind.DIVIDE;
      case MULTIPLY_ASSIGNMENT -> Tree.Kind.MULTIPLY;
      case REMAINDER_ASSIGNMENT -> Tree.Kind.REMAINDER;
      case MINUS_ASSIGNMENT -> Tree.Kind.MINUS;
      case PLUS_ASSIGNMENT -> Tree.Kind.PLUS;
      case LEFT_SHIFT_ASSIGNMENT -> Tree.Kind.LEFT_SHIFT;
      case RIGHT_SHIFT_ASSIGNMENT -> Tree.Kind.RIGHT_SHIFT;
      case UNSIGNED_RIGHT_SHIFT_ASSIGNMENT -> Tree.Kind.UNSIGNED_RIGHT_SHIFT;
      case AND_ASSIGNMENT -> Tree.Kind.AND;
      case OR_ASSIGNMENT -> Tree.Kind.OR;
      case XOR_ASSIGNMENT -> Tree.Kind.XOR;
      default -> Tree.Kind.ERRONEOUS;
    };
  }

  @Override
  public Node visitCompoundAssignment(CompoundAssignmentTree tree, Void p) {
    // According the JLS 15.26.2, E1 op= E2 is equivalent to
    // E1 = (T) ((E1) op (E2)), where T is the type of E1,
    // except that E1 is evaluated only once.
    //

    Tree.Kind kind = tree.getKind();
    switch (kind) {
      case DIVIDE_ASSIGNMENT, MULTIPLY_ASSIGNMENT, REMAINDER_ASSIGNMENT -> {
        // see JLS 15.17 and 15.26.2
        Node targetLHS = scan(tree.getVariable(), p);
        Node value = scan(tree.getExpression(), p);

        TypeMirror leftType = TreeUtils.typeOf(tree.getVariable());
        TypeMirror rightType = TreeUtils.typeOf(tree.getExpression());
        TypeMirror promotedType = binaryPromotedType(leftType, rightType);
        Node targetRHS = binaryNumericPromotion(targetLHS, promotedType);
        value = binaryNumericPromotion(value, promotedType);

        BinaryTree operTree =
            treeBuilder.buildBinary(
                promotedType, withoutAssignment(kind), tree.getVariable(), tree.getExpression());
        handleArtificialTree(operTree);
        Node operNode;
        if (kind == Tree.Kind.MULTIPLY_ASSIGNMENT) {
          operNode = new NumericalMultiplicationNode(operTree, targetRHS, value);
          extendWithNode(operNode);
        } else if (kind == Tree.Kind.DIVIDE_ASSIGNMENT) {
          if (TypesUtils.isIntegralPrimitive(promotedType)) {
            operNode = new IntegerDivisionNode(operTree, targetRHS, value);
            extendWithNodeWithException(operNode, arithmeticExceptionType);
          } else {
            operNode = new FloatingDivisionNode(operTree, targetRHS, value);
            // No exception: floating-point division by zero yields Infinity or NaN.
            extendWithNode(operNode);
          }
        } else {
          assert kind == Tree.Kind.REMAINDER_ASSIGNMENT;
          if (TypesUtils.isIntegralPrimitive(promotedType)) {
            operNode = new IntegerRemainderNode(operTree, targetRHS, value);
            extendWithNodeWithException(operNode, arithmeticExceptionType);
          } else {
            operNode = new FloatingRemainderNode(operTree, targetRHS, value);
            // No exception: floating-point remainder by zero yields NaN.
            extendWithNode(operNode);
          }
        }

        TypeMirror castType = TypeAnnotationUtils.unannotatedType(leftType);
        TypeCastTree castTree = treeBuilder.buildTypeCast(castType, operTree);
        handleArtificialTree(castTree);
        TypeCastNode castNode = new TypeCastNode(castTree, operNode, castType, types);
        castNode.setInSource(false);
        extendWithNode(castNode);

        AssignmentNode assignNode = new AssignmentNode(tree, targetLHS, castNode);
        extendWithNode(assignNode);
        return assignNode;
      }

      case MINUS_ASSIGNMENT, PLUS_ASSIGNMENT -> {
        // see JLS 15.18 and 15.26.2

        Node targetLHS = scan(tree.getVariable(), p);
        Node value = scan(tree.getExpression(), p);

        TypeMirror leftType = TreeUtils.typeOf(tree.getVariable());
        TypeMirror rightType = TreeUtils.typeOf(tree.getExpression());

        if (TypesUtils.isString(leftType) || TypesUtils.isString(rightType)) {
          assert (kind == Tree.Kind.PLUS_ASSIGNMENT);
          Node targetRHS = stringConversion(targetLHS);
          value = stringConversion(value);
          BinaryTree operTree =
              treeBuilder.buildBinary(
                  leftType, withoutAssignment(kind), tree.getVariable(), tree.getExpression());
          handleArtificialTree(operTree);
          Node operNode = new StringConcatenateNode(operTree, targetRHS, value);
          extendWithNode(operNode);
          AssignmentNode assignNode = new AssignmentNode(tree, targetLHS, operNode);
          extendWithNode(assignNode);
          return assignNode;
        } else {
          TypeMirror promotedType = binaryPromotedType(leftType, rightType);
          Node targetRHS = binaryNumericPromotion(targetLHS, promotedType);
          value = binaryNumericPromotion(value, promotedType);

          BinaryTree operTree =
              treeBuilder.buildBinary(
                  promotedType, withoutAssignment(kind), tree.getVariable(), tree.getExpression());
          handleArtificialTree(operTree);
          Node operNode;
          if (kind == Tree.Kind.PLUS_ASSIGNMENT) {
            operNode = new NumericalAdditionNode(operTree, targetRHS, value);
          } else {
            assert kind == Tree.Kind.MINUS_ASSIGNMENT;
            operNode = new NumericalSubtractionNode(operTree, targetRHS, value);
          }
          extendWithNode(operNode);

          TypeMirror castType = TypeAnnotationUtils.unannotatedType(leftType);
          TypeCastTree castTree = treeBuilder.buildTypeCast(castType, operTree);
          handleArtificialTree(castTree);
          TypeCastNode castNode = new TypeCastNode(castTree, operNode, castType, types);
          castNode.setInSource(false);
          extendWithNode(castNode);

          // Map the compound assignment tree to an assignment node, which
          // will have the correct type.
          AssignmentNode assignNode = new AssignmentNode(tree, targetLHS, castNode);
          extendWithNode(assignNode);
          return assignNode;
        }
      }

      case LEFT_SHIFT_ASSIGNMENT, RIGHT_SHIFT_ASSIGNMENT, UNSIGNED_RIGHT_SHIFT_ASSIGNMENT -> {
        // see JLS 15.19 and 15.26.2
        Node targetLHS = scan(tree.getVariable(), p);
        Node value = scan(tree.getExpression(), p);

        TypeMirror leftType = TreeUtils.typeOf(tree.getVariable());

        Node targetRHS = unaryNumericPromotion(targetLHS);
        value = unaryNumericPromotion(value);

        BinaryTree operTree =
            treeBuilder.buildBinary(
                leftType, withoutAssignment(kind), tree.getVariable(), tree.getExpression());
        handleArtificialTree(operTree);
        Node operNode;
        if (kind == Tree.Kind.LEFT_SHIFT_ASSIGNMENT) {
          operNode = new LeftShiftNode(operTree, targetRHS, value);
        } else if (kind == Tree.Kind.RIGHT_SHIFT_ASSIGNMENT) {
          operNode = new SignedRightShiftNode(operTree, targetRHS, value);
        } else {
          assert kind == Tree.Kind.UNSIGNED_RIGHT_SHIFT_ASSIGNMENT;
          operNode = new UnsignedRightShiftNode(operTree, targetRHS, value);
        }
        extendWithNode(operNode);

        TypeMirror castType = TypeAnnotationUtils.unannotatedType(leftType);
        TypeCastTree castTree = treeBuilder.buildTypeCast(castType, operTree);
        handleArtificialTree(castTree);
        TypeCastNode castNode = new TypeCastNode(castTree, operNode, castType, types);
        castNode.setInSource(false);
        extendWithNode(castNode);

        AssignmentNode assignNode = new AssignmentNode(tree, targetLHS, castNode);
        extendWithNode(assignNode);
        return assignNode;
      }

      case AND_ASSIGNMENT, OR_ASSIGNMENT, XOR_ASSIGNMENT -> {
        // see JLS 15.22
        Node targetLHS = scan(tree.getVariable(), p);
        Node value = scan(tree.getExpression(), p);

        TypeMirror leftType = TreeUtils.typeOf(tree.getVariable());
        TypeMirror rightType = TreeUtils.typeOf(tree.getExpression());

        Node targetRHS;
        if (TypesUtils.isNumericAfterUnboxing(leftType, types)
            && TypesUtils.isNumericAfterUnboxing(rightType, types)) {
          TypeMirror promotedType = binaryPromotedType(leftType, rightType);
          targetRHS = binaryNumericPromotion(targetLHS, promotedType);
          value = binaryNumericPromotion(value, promotedType);
        } else if (TypesUtils.isBooleanAfterUnboxing(leftType, types)
            && TypesUtils.isBooleanAfterUnboxing(rightType, types)) {
          targetRHS = unbox(targetLHS);
          value = unbox(value);
        } else {
          throw new BugInCF("Both arguments to logical operation must be numeric or boolean");
        }

        BinaryTree operTree =
            treeBuilder.buildBinary(
                leftType, withoutAssignment(kind), tree.getVariable(), tree.getExpression());
        handleArtificialTree(operTree);
        Node operNode;
        if (kind == Tree.Kind.AND_ASSIGNMENT) {
          operNode = new BitwiseAndNode(operTree, targetRHS, value);
        } else if (kind == Tree.Kind.OR_ASSIGNMENT) {
          operNode = new BitwiseOrNode(operTree, targetRHS, value);
        } else {
          assert kind == Tree.Kind.XOR_ASSIGNMENT;
          operNode = new BitwiseXorNode(operTree, targetRHS, value);
        }
        extendWithNode(operNode);

        TypeMirror castType = TypeAnnotationUtils.unannotatedType(leftType);
        TypeCastTree castTree = treeBuilder.buildTypeCast(castType, operTree);
        handleArtificialTree(castTree);
        TypeCastNode castNode = new TypeCastNode(castTree, operNode, castType, types);
        castNode.setInSource(false);
        extendWithNode(castNode);

        AssignmentNode assignNode = new AssignmentNode(tree, targetLHS, castNode);
        extendWithNode(assignNode);
        return assignNode;
      }
      default -> throw new BugInCF("unexpected compound assignment type");
    }
  }

  @Override
  public Node visitUnary(UnaryTree tree, Void p) {
    Node result;
    Tree.Kind kind = tree.getKind();
    switch (kind) {
      case BITWISE_COMPLEMENT:
      case UNARY_MINUS:
      case UNARY_PLUS:
        {
          // see JLS 15.14 and 15.15
          Node expr = scan(tree.getExpression(), p);
          expr = unaryNumericPromotion(expr);

          result =
              switch (kind) {
                case BITWISE_COMPLEMENT -> new BitwiseComplementNode(tree, expr);
                case UNARY_MINUS -> new NumericalMinusNode(tree, expr);
                case UNARY_PLUS -> new NumericalPlusNode(tree, expr);
                default -> throw new BugInCF("Unexpected unary tree kind: " + kind);
              };
          extendWithNode(result);
          return result;
        }

      case LOGICAL_COMPLEMENT:
        {
          // see JLS 15.15.6
          Node expr = scan(tree.getExpression(), p);
          result = new ConditionalNotNode(tree, unbox(expr));
          extendWithNode(result);
          return result;
        }

      case POSTFIX_DECREMENT:
      case POSTFIX_INCREMENT:
      case PREFIX_DECREMENT:
      case PREFIX_INCREMENT:
        {
          ExpressionTree exprTree = tree.getExpression();
          Node expr = scan(exprTree, p);

          boolean isIncrement =
              kind == Tree.Kind.POSTFIX_INCREMENT || kind == Tree.Kind.PREFIX_INCREMENT;
          boolean isPostfix =
              kind == Tree.Kind.POSTFIX_INCREMENT || kind == Tree.Kind.POSTFIX_DECREMENT;

          VariableTree tempVarDecl = null;
          if (isPostfix) {
            TypeMirror exprType = TreeUtils.typeOf(exprTree);
            tempVarDecl =
                treeBuilder.buildVariableDecl(
                    exprType,
                    uniqueName("tempPostfix"),
                    TreePathUtil.findNearestEnclosingElement(getCurrentPath()),
                    tree.getExpression());
            handleArtificialTree(tempVarDecl);
            VariableDeclarationNode tempVarDeclNode = new VariableDeclarationNode(tempVarDecl);
            tempVarDeclNode.setInSource(false);
            extendWithNode(tempVarDeclNode);

            Tree tempVar = treeBuilder.buildVariableUse(tempVarDecl);
            handleArtificialTree(tempVar);
            Node tempVarNode = new LocalVariableNode(tempVar);
            tempVarNode.setInSource(false);
            extendWithNode(tempVarNode);

            AssignmentNode tempAssignNode = new AssignmentNode(tree, tempVarNode, expr);
            tempAssignNode.setInSource(false);
            extendWithNode(tempAssignNode);
          }
          // Call createIncrementOrDecrementAssign even for a postfix expression, whose result is
          // not unaryAssign:  the call adds the increment or decrement to the CFG.
          AssignmentNode unaryAssign =
              createIncrementOrDecrementAssign(tree, expr, isIncrement, isPostfix);
          if (tempVarDecl == null) {
            return unaryAssign;
          }
          // The result of a postfix expression is the old value, saved in the temporary
          // variable.  Read the temporary variable after the increment or decrement, so that the
          // result is the last node of the expression.  A conversion of the result, such as the
          // boxing in `Object o = i++;`, is inserted after the result, and so it follows the
          // increment or decrement, as it does in Java.
          Tree resultExpr = treeBuilder.buildVariableUse(tempVarDecl);
          handleArtificialTree(resultExpr);
          result = new LocalVariableNode(resultExpr);
          result.setInSource(false);
          extendWithNode(result);
          return result;
        }

      case OTHER:
      default:
        // special node NLLCHK
        if (tree.toString().startsWith("<*nullchk*>")) {
          Node expr = scan(tree.getExpression(), p);
          result = new NullChkNode(tree, expr);
          extendWithNodeWithException(result, nullPointerExceptionType);
          return result;
        }

        throw new BugInCF("Unknown kind (" + kind + ") of unary expression: " + tree);
    }
  }

  /**
   * Creates an assignment node that represents an increment or decrement.
   *
   * @param unaryTree increment or decrement tree
   * @param expr expression node to be incremented or decremented
   * @param isIncrement true when it's an increment
   * @param isPostfix true if {@code unaryTree} is a postfix increment or decrement
   * @return assignment node for corresponding increment or decrement
   */
  private AssignmentNode createIncrementOrDecrementAssign(
      UnaryTree unaryTree, Node expr, boolean isIncrement, boolean isPostfix) {
    ExpressionTree exprTree = (ExpressionTree) expr.getTree();
    TypeMirror exprType = expr.getType();
    TypeMirror oneType = types.getPrimitiveType(TypeKind.INT);
    TypeMirror promotedType = binaryPromotedType(exprType, oneType);

    LiteralTree oneTree = treeBuilder.buildLiteral(1);
    handleArtificialTree(oneTree);

    Node exprRHS = binaryNumericPromotion(expr, promotedType);
    Node one = new IntegerLiteralNode(oneTree);
    one.setInSource(false);
    extendWithNode(one);
    one = binaryNumericPromotion(one, promotedType);

    BinaryTree operTree =
        treeBuilder.buildBinary(
            promotedType, isIncrement ? Tree.Kind.PLUS : Tree.Kind.MINUS, exprTree, oneTree);
    if (isPostfix) {
      postfixTreeToCfgNodes.put(unaryTree, operTree);
    }
    handleArtificialTree(operTree);

    Node operNode;
    if (isIncrement) {
      operNode = new NumericalAdditionNode(operTree, exprRHS, one);
    } else {
      operNode = new NumericalSubtractionNode(operTree, exprRHS, one);
    }
    operNode.setInSource(false);
    extendWithNode(operNode);

    Node narrowed = narrowAndBox(operNode, exprType);

    Tree target;
    if (isPostfix) {
      target = treeBuilder.buildAssignment(exprTree, (ExpressionTree) narrowed.getTree());
      handleArtificialTree(target);
    } else {
      target = unaryTree;
    }

    AssignmentNode assignNode = new AssignmentNode(target, expr, narrowed);
    assignNode.setInSource(false);
    extendWithNode(assignNode);
    return assignNode;
  }

  @Override
  public Node visitBinary(BinaryTree tree, Void p) {
    // Note that for binary operations it is important to perform any required promotion on the
    // left operand before generating any Nodes for the right operand, because labels must be
    // inserted AFTER ALL preceding Nodes and BEFORE ALL following Nodes.
    Node r;
    Tree leftTree = tree.getLeftOperand();
    Tree rightTree = tree.getRightOperand();

    // This `switch` statement sets `r`; afterward, `extendWithNode(r)` is called.
    // If rNodeAlreadyAdded is true, then don't call `extendWithNode(r)` afterward.
    boolean rNodeAlreadyAdded = false;
    Tree.Kind kind = tree.getKind();
    switch (kind) {
      case DIVIDE, MULTIPLY, REMAINDER -> {
        // see JLS 15.17

        TypeMirror leftType = TreeUtils.typeOf(leftTree);
        TypeMirror rightType = TreeUtils.typeOf(rightTree);
        TypeMirror promotedType = binaryPromotedType(leftType, rightType);

        Node left = binaryNumericPromotion(scan(leftTree, p), promotedType);
        Node right = binaryNumericPromotion(scan(rightTree, p), promotedType);

        if (kind == Tree.Kind.MULTIPLY) {
          r = new NumericalMultiplicationNode(tree, left, right);
        } else if (kind == Tree.Kind.DIVIDE) {
          if (TypesUtils.isIntegralPrimitive(promotedType)) {
            r = new IntegerDivisionNode(tree, left, right);
            extendWithNodeWithException(r, arithmeticExceptionType);
            rNodeAlreadyAdded = true;
          } else {
            r = new FloatingDivisionNode(tree, left, right);
          }
        } else {
          assert kind == Tree.Kind.REMAINDER;
          if (TypesUtils.isIntegralPrimitive(promotedType)) {
            r = new IntegerRemainderNode(tree, left, right);
            extendWithNodeWithException(r, arithmeticExceptionType);
            rNodeAlreadyAdded = true;
          } else {
            r = new FloatingRemainderNode(tree, left, right);
          }
        }
      }

      case MINUS, PLUS -> {
        // see JLS 15.18

        TypeMirror leftType = TreeUtils.typeOf(leftTree);
        TypeMirror rightType = TreeUtils.typeOf(rightTree);

        if (TypesUtils.isString(leftType) || TypesUtils.isString(rightType)) {
          assert (kind == Tree.Kind.PLUS);
          // The left operand's string conversion, which might throw, precedes the evaluation of
          // the right operand (JLS 15.7.1).  Code compiled by javac 9-18 (for a target of 9 or
          // later) instead evaluates every operand of a chain of concatenations before converting
          // any of them (JDK-8273914).  When such code runs, an exception thrown by the left
          // operand's conversion follows the right operand's side effects, but this CFG's
          // exceptional edge from that conversion omits those side effects.
          Node left = stringConversion(scan(leftTree, p));
          Node right = stringConversion(scan(rightTree, p));
          r = new StringConcatenateNode(tree, left, right);
        } else {
          TypeMirror promotedType = binaryPromotedType(leftType, rightType);
          Node left = binaryNumericPromotion(scan(leftTree, p), promotedType);
          Node right = binaryNumericPromotion(scan(rightTree, p), promotedType);

          // TODO: Decide whether to deal with floating-point value
          // set conversion.
          if (kind == Tree.Kind.PLUS) {
            r = new NumericalAdditionNode(tree, left, right);
          } else {
            assert kind == Tree.Kind.MINUS;
            r = new NumericalSubtractionNode(tree, left, right);
          }
        }
      }

      case LEFT_SHIFT, RIGHT_SHIFT, UNSIGNED_RIGHT_SHIFT -> {
        // see JLS 15.19

        Node left = unaryNumericPromotion(scan(leftTree, p));
        Node right = unaryNumericPromotion(scan(rightTree, p));

        if (kind == Tree.Kind.LEFT_SHIFT) {
          r = new LeftShiftNode(tree, left, right);
        } else if (kind == Tree.Kind.RIGHT_SHIFT) {
          r = new SignedRightShiftNode(tree, left, right);
        } else {
          assert kind == Tree.Kind.UNSIGNED_RIGHT_SHIFT;
          r = new UnsignedRightShiftNode(tree, left, right);
        }
      }

      case GREATER_THAN, GREATER_THAN_EQUAL, LESS_THAN, LESS_THAN_EQUAL -> {
        // see JLS 15.20.1
        TypeMirror promotedType =
            binaryPromotedType(TreeUtils.typeOf(leftTree), TreeUtils.typeOf(rightTree));
        Node left = binaryNumericPromotion(scan(leftTree, p), promotedType);
        Node right = binaryNumericPromotion(scan(rightTree, p), promotedType);

        if (kind == Tree.Kind.GREATER_THAN) {
          r = new GreaterThanNode(tree, left, right);
        } else if (kind == Tree.Kind.GREATER_THAN_EQUAL) {
          r = new GreaterThanOrEqualNode(tree, left, right);
        } else if (kind == Tree.Kind.LESS_THAN) {
          r = new LessThanNode(tree, left, right);
        } else {
          assert kind == Tree.Kind.LESS_THAN_EQUAL;
          r = new LessThanOrEqualNode(tree, left, right);
        }
      }

      case EQUAL_TO, NOT_EQUAL_TO -> {
        // see JLS 15.21
        TreeInfo leftInfo = getTreeInfo(leftTree);
        TreeInfo rightInfo = getTreeInfo(rightTree);
        Node left = scan(leftTree, p);
        Node right = scan(rightTree, p);

        if (leftInfo.isNumericAfterUnboxing()
            && rightInfo.isNumericAfterUnboxing()
            && !(leftInfo.isUnboxable() && rightInfo.isUnboxable())) {
          // JLS 15.21.1 numerical equality
          TypeMirror promotedType =
              binaryPromotedType(leftInfo.unboxedType(), rightInfo.unboxedType());
          left = binaryNumericPromotion(left, promotedType);
          right = binaryNumericPromotion(right, promotedType);
        } else if (leftInfo.isBooleanAfterUnboxing()
            && rightInfo.isBooleanAfterUnboxing()
            && !(leftInfo.isUnboxable() && rightInfo.isUnboxable())) {
          // JLS 15.21.2 boolean equality
          left = unboxAsNeeded(left, leftInfo.isUnboxable());
          right = unboxAsNeeded(right, rightInfo.isUnboxable());
        }

        if (kind == Tree.Kind.EQUAL_TO) {
          r = new EqualToNode(tree, left, right);
        } else {
          assert kind == Tree.Kind.NOT_EQUAL_TO;
          r = new NotEqualNode(tree, left, right);
        }
      }

      case AND, OR, XOR -> {
        // see JLS 15.22
        TypeMirror leftType = TreeUtils.typeOf(leftTree);
        TypeMirror rightType = TreeUtils.typeOf(rightTree);
        boolean isBooleanOp =
            TypesUtils.isBooleanAfterUnboxing(leftType, types)
                && TypesUtils.isBooleanAfterUnboxing(rightType, types);

        Node left;
        Node right;

        if (isBooleanOp) {
          left = unbox(scan(leftTree, p));
          right = unbox(scan(rightTree, p));
        } else if (TypesUtils.isNumericAfterUnboxing(leftType, types)
            && TypesUtils.isNumericAfterUnboxing(rightType, types)) {
          TypeMirror promotedType = binaryPromotedType(leftType, rightType);
          left = binaryNumericPromotion(scan(leftTree, p), promotedType);
          right = binaryNumericPromotion(scan(rightTree, p), promotedType);
        } else {
          left = unbox(scan(leftTree, p));
          right = unbox(scan(rightTree, p));
        }

        if (kind == Tree.Kind.AND) {
          r = new BitwiseAndNode(tree, left, right);
        } else if (kind == Tree.Kind.OR) {
          r = new BitwiseOrNode(tree, left, right);
        } else {
          assert kind == Tree.Kind.XOR;
          r = new BitwiseXorNode(tree, left, right);
        }
      }

      case CONDITIONAL_AND, CONDITIONAL_OR -> {
        // see JLS 15.23 and 15.24

        // all necessary labels
        Label rightStartLabel = new Label();
        Label shortCircuitLabel = new Label();

        // left-hand side
        Node left = scan(leftTree, p);

        ConditionalJump cjump;
        if (kind == Tree.Kind.CONDITIONAL_AND) {
          cjump = new ConditionalJump(rightStartLabel, shortCircuitLabel);
          cjump.setFalseFlowRule(FlowRule.ELSE_TO_ELSE);
        } else {
          cjump = new ConditionalJump(shortCircuitLabel, rightStartLabel);
          cjump.setTrueFlowRule(FlowRule.THEN_TO_THEN);
        }
        extendWithExtendedNode(cjump);

        // right-hand side
        addLabelForNextNode(rightStartLabel);
        Node right = scan(rightTree, p);

        // conditional expression itself
        addLabelForNextNode(shortCircuitLabel);
        if (kind == Tree.Kind.CONDITIONAL_AND) {
          r = new ConditionalAndNode(tree, left, right);
        } else {
          r = new ConditionalOrNode(tree, left, right);
        }
      }
      default -> throw new BugInCF("unexpected binary tree: " + kind);
    }
    assert r != null : "unexpected binary tree";
    if (!rNodeAlreadyAdded) {
      extendWithNode(r);
    }
    return r;
  }

  @Override
  public Node visitTypeCast(TypeCastTree tree, Void p) {
    Node operand = scan(tree.getExpression(), p);
    TypeMirror type = TreeUtils.typeOf(tree.getType());
    Node node = new TypeCastNode(tree, operand, type, types);

    extendWithNodeWithException(node, classCastExceptionType);
    return node;
  }

  @Override
  public Node visitInstanceOf(InstanceOfTree tree, Void p) {
    InstanceOfNode instanceOfNode;
    Node operand = scan(tree.getExpression(), p);
    Tree patternTree = tree.getPattern();
    if (patternTree != null) {
      Node pattern = scan(patternTree, p);
      instanceOfNode = new InstanceOfNode(tree, operand, pattern, pattern.getType(), types);
    } else {
      TypeMirror refType = TreeUtils.typeOf(tree.getType());
      instanceOfNode = new InstanceOfNode(tree, operand, refType, types);
    }
    extendWithNode(instanceOfNode);
    return instanceOfNode;
  }

  /**
   * Visits an AnyPatternTree.
   *
   * @param anyPatternTree an AnyPatternTree, typed as Tree so the Checker Framework compiles under
   *     JDK 21 and earlier
   * @param unused an unused parameter
   * @return the result of visiting the tree
   */
  private Node visitAnyPattern22(Tree anyPatternTree, Void unused) {
    AnyPatternNode anyPatternNode =
        new AnyPatternNode(TreeUtils.typeOf(anyPatternTree), anyPatternTree);
    extendWithNode(anyPatternNode);
    return anyPatternNode;
  }

  @Override
  public Node visitBindingPattern(BindingPatternTree bindingPatternTree, Void unused) {
    ClassTree enclosingClass = TreePathUtil.enclosingClass(getCurrentPath());
    TypeElement classElem = TreeUtils.elementFromDeclaration(enclosingClass);
    Node receiver = new ImplicitThisNode(classElem.asType());
    VariableTree varTree = bindingPatternTree.getVariable();
    VariableDeclarationNode variableDeclarationNode = new VariableDeclarationNode(varTree);
    extendWithNode(variableDeclarationNode);
    LocalVariableNode varNode = new LocalVariableNode(varTree, receiver);
    extendWithNode(varNode);
    return varNode;
  }

  /**
   * Visits a DeconstructionPatternTree.
   *
   * @param deconstructionPatternTree a DeconstructionPatternTree, typed as Tree so the Checker
   *     Framework compiles under JDK 20 and earlier
   * @param p an unused parameter
   * @return the result of visiting the tree
   */
  public Node visitDeconstructionPattern21(Tree deconstructionPatternTree, Void p) {
    List<? extends Tree> nestedPatternTrees =
        DeconstructionPatternUtils.getNestedPatterns(deconstructionPatternTree);
    List<Node> nestedPatterns = new ArrayList<>(nestedPatternTrees.size());
    for (Tree pattern : nestedPatternTrees) {
      nestedPatterns.add(scan(pattern, p));
    }
    DeconstructorPatternNode dcpN =
        new DeconstructorPatternNode(
            TreeUtils.typeOf(deconstructionPatternTree), deconstructionPatternTree, nestedPatterns);
    extendWithNode(dcpN);
    return dcpN;
  }

  @Override
  public Node visitArrayAccess(ArrayAccessTree tree, Void p) {
    Node array = scan(tree.getExpression(), p);
    Node index = unaryNumericPromotion(scan(tree.getIndex(), p));
    Node arrayAccess = new ArrayAccessNode(tree, array, index);
    extendWithNodeWithExceptions(
        arrayAccess,
        mayBeNull(array)
            ? arrayAccessExceptionTypes
            : Collections.singleton(arrayIndexOutOfBoundsExceptionType));
    return arrayAccess;
  }

  @Override
  public Node visitMemberSelect(MemberSelectTree tree, Void p) {
    Node expr = scan(tree.getExpression(), p);
    if (!TreeUtils.isFieldAccess(tree)) {
      // Could be a selector of a class or package
      Element element = TreeUtils.elementFromUse(tree);
      if (ElementUtils.isTypeElement(element)) {
        ClassNameNode result = new ClassNameNode(tree, expr);
        extendWithClassNameNode(result);
        return result;
      } else if (element.getKind() == ElementKind.PACKAGE) {
        Node result = new PackageNameNode(tree, (PackageNameNode) expr);
        extendWithNode(result);
        return result;
      } else {
        throw new BugInCF("Unexpected element kind: " + element.getKind());
      }
    }

    Node node = new FieldAccessNode(tree, expr);

    Element element = TreeUtils.elementFromUse(tree);
    extendWithNode(node, accessMayThrowNullPointerException(element, expr));

    return node;
  }

  @Override
  public Node visitMemberReference(MemberReferenceTree tree, Void p) {
    Tree enclosingExpr = tree.getQualifierExpression();
    Node qualifier = null;
    if (enclosingExpr != null) {
      qualifier = scan(enclosingExpr, p);
    }

    // Creating a bound method reference, such as `expr::method`, throws a NullPointerException if
    // the qualifier is null (JLS 15.13.3).  Other kinds of member reference have a type or `super`
    // as their qualifier.  On normal completion, the result is never null.
    boolean mayThrowNullPointerException =
        qualifier != null
            && MemberReferenceKind.getMemberReferenceKind(tree) == MemberReferenceKind.BOUND
            && mayBeNull(qualifier);

    Node node = new FunctionalInterfaceNode(tree);
    extendWithNode(node, mayThrowNullPointerException);

    return node;
  }

  @Override
  public Node visitIdentifier(IdentifierTree tree, Void p) {
    Node node;
    if (TreeUtils.isFieldAccess(tree)) {
      Node receiver = getReceiver(tree);
      node = new FieldAccessNode(tree, receiver);
    } else {
      Element element = TreeUtils.elementFromUse(tree);
      switch (element.getKind()) {
        case FIELD -> {
          // Note that "this"/"super" is a field, but not a field access.
          if (element.getSimpleName().contentEquals("this")) {
            node = new ExplicitThisNode(tree);
          } else {
            node = new SuperNode(tree);
          }
        }
        case EXCEPTION_PARAMETER, LOCAL_VARIABLE, RESOURCE_VARIABLE, PARAMETER, BINDING_VARIABLE ->
            node = new LocalVariableNode(tree);
        case PACKAGE -> node = new PackageNameNode(tree);
        default -> {
          if (ElementUtils.isTypeDeclaration(element)) {
            node = new ClassNameNode(tree);
          } else {
            throw new BugInCF("bad element kind " + element.getKind());
          }
        }
      }
    }
    if (node instanceof ClassNameNode classNameNode) {
      extendWithClassNameNode(classNameNode);
    } else {
      extendWithNode(node);
    }
    return node;
  }

  @Override
  public Node visitLiteral(LiteralTree tree, Void p) {
    Node r =
        switch (tree.getKind()) {
          case BOOLEAN_LITERAL -> new BooleanLiteralNode(tree);
          case CHAR_LITERAL -> new CharacterLiteralNode(tree);
          case DOUBLE_LITERAL -> new DoubleLiteralNode(tree);
          case FLOAT_LITERAL -> new FloatLiteralNode(tree);
          case INT_LITERAL -> new IntegerLiteralNode(tree);
          case LONG_LITERAL -> new LongLiteralNode(tree);
          case NULL_LITERAL -> new NullLiteralNode(tree);
          case STRING_LITERAL -> new StringLiteralNode(tree);
          default -> throw new BugInCF("unexpected literal tree: " + tree);
        };
    extendWithNode(r);
    return r;
  }

  @Override
  public Node visitPrimitiveType(PrimitiveTypeTree tree, Void p) {
    Node result = new PrimitiveTypeNode(tree, types);
    extendWithNode(result);
    return result;
  }

  @Override
  public Node visitArrayType(ArrayTypeTree tree, Void p) {
    Node result = new ArrayTypeNode(tree, types);
    extendWithNode(result);
    return result;
  }

  @Override
  public Node visitParameterizedType(ParameterizedTypeTree tree, Void p) {
    Node result = new ParameterizedTypeNode(tree);
    extendWithNode(result);
    return result;
  }

  @Override
  public Node visitUnionType(UnionTypeTree tree, Void p) {
    throw new BugInCF("UnionTypeTree is unexpected in AST to CFG translation: " + tree);
  }

  @Override
  public Node visitTypeParameter(TypeParameterTree tree, Void p) {
    throw new BugInCF("TypeParameterTree is unexpected in AST to CFG translation");
  }

  @Override
  public Node visitWildcard(WildcardTree tree, Void p) {
    throw new BugInCF("WildcardTree is unexpected in AST to CFG translation");
  }

  @Override
  public Node visitModifiers(ModifiersTree tree, Void p) {
    throw new BugInCF("ModifiersTree is unexpected in AST to CFG translation");
  }

  @Override
  public Node visitAnnotation(AnnotationTree tree, Void p) {
    throw new BugInCF("AnnotationTree is unexpected in AST to CFG translation");
  }

  @Override
  public Node visitAnnotatedType(AnnotatedTypeTree tree, Void p) {
    return scan(tree.getUnderlyingType(), p);
  }

  @Override
  public Node visitOther(Tree tree, Void p) {
    throw new BugInCF("Unknown AST element encountered in AST to CFG translation.");
  }

  @Override
  public Node visitErroneous(ErroneousTree tree, Void p) {
    throw new BugInCF("ErroneousTree is unexpected in AST to CFG translation: " + tree);
  }

  /**
   * Returns the TypeMirror for the given class.
   *
   * @param clazz a class
   * @return the TypeMirror for the class
   */
  protected TypeMirror getTypeMirror(Class<?> clazz) {
    return TypesUtils.typeFromClass(clazz, types, elements);
  }

  /**
   * Returns the TypeMirror for the given class, or {@code null} if the type is not present.
   *
   * <p>This can be used to handle system types that are not present. For example, in Java code that
   * is translated to JavaScript using j2cl, the custom bootclasspath contains APIs that are
   * emulated in JavaScript, so some types such as OutOfMemoryError are deliberately not present.
   *
   * @param clazz a class, which must have a canonical name
   * @return the TypeMirror for the class, or {@code null} if the type is not present
   */
  protected @Nullable TypeMirror maybeGetTypeMirror(Class<?> clazz) {
    String name = clazz.getCanonicalName();
    assert name != null : clazz + " does not have a canonical name";
    TypeElement element = elements.getTypeElement(name);
    if (element == null) {
      return null;
    }
    return element.asType();
  }

  /**
   * Returns the type {@code java.lang.MatchException}, which a switch throws when no case matches.
   * Returns {@code RuntimeException} if {@code MatchException} is not present (it was added in Java
   * 21).
   *
   * @return the type {@code java.lang.MatchException}, or {@code RuntimeException}
   */
  private TypeMirror getMatchExceptionType() {
    // Look up the type by name, because MatchException is not present in JDKs before 21.
    TypeElement element = elements.getTypeElement("java.lang.MatchException");
    if (element != null) {
      return element.asType();
    }
    return getTypeMirror(RuntimeException.class);
  }

  /**
   * Visits a YieldTree.
   *
   * @param yieldTree a YieldTree, typed as Tree to be backward-compatible
   * @param p parameter
   * @return the result of visiting the yield tree
   */
  @Override
  public Node visitYield(YieldTree yieldTree, Void p) {
    ExpressionTree resultExpression = yieldTree.getValue();
    switchBuilder.buildSwitchExpressionResult(resultExpression);
    return null;
  }
}
