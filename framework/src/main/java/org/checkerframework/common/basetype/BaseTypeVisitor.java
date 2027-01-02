package org.checkerframework.common.basetype;

import com.github.javaparser.ParseProblemException;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import com.github.javaparser.printer.DefaultPrettyPrinter;
import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BindingPatternTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.IntersectionTypeTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LineMap;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberReferenceTree.ReferenceMode;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ModifiersTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Symbol.ClassSymbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.tree.JCTree;
import com.sun.tools.javac.tree.JCTree.JCFieldAccess;
import com.sun.tools.javac.tree.JCTree.JCIdent;
import com.sun.tools.javac.tree.TreeInfo;
import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.Vector;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.Name;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.tools.Diagnostic;
import org.checkerframework.checker.compilermsgs.qual.CompilerMessageKey;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.wholeprograminference.WholeProgramInference;
import org.checkerframework.dataflow.analysis.Analysis;
import org.checkerframework.dataflow.analysis.ReturnStatementStore;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.ReturnNode;
import org.checkerframework.dataflow.expression.FormalParameter;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionConverter;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.Impure;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import org.checkerframework.dataflow.util.NodeUtils;
import org.checkerframework.dataflow.util.PurityChecker;
import org.checkerframework.dataflow.util.PurityChecker.PurityResult;
import org.checkerframework.dataflow.util.PurityChecker.PurityResult.ImpurityReason;
import org.checkerframework.dataflow.util.PurityKind;
import org.checkerframework.dataflow.util.PurityUtils;
import org.checkerframework.framework.ajava.AnnotationEqualityVisitor;
import org.checkerframework.framework.ajava.ExpectedTreesVisitor;
import org.checkerframework.framework.ajava.InsertAjavaAnnotations;
import org.checkerframework.framework.ajava.JointVisitorWithDefaultAction;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFAbstractValue;
import org.checkerframework.framework.qual.DefaultQualifier;
import org.checkerframework.framework.qual.HasQualifierParameter;
import org.checkerframework.framework.qual.Unused;
import org.checkerframework.framework.source.DiagMessage;
import org.checkerframework.framework.source.SourceVisitor;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeFactory.FnInterfaceAndType;
import org.checkerframework.framework.type.AnnotatedTypeFactory.ParameterizedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedPrimitiveType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedUnionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.AnnotatedTypeParameterBounds;
import org.checkerframework.framework.type.DeclarationsIntoElements;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.TypeHierarchy;
import org.checkerframework.framework.type.TypesIntoElements;
import org.checkerframework.framework.type.poly.QualifierPolymorphism;
import org.checkerframework.framework.type.visitor.SimpleAnnotatedTypeScanner;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.Contract;
import org.checkerframework.framework.util.Contract.ConditionalPostcondition;
import org.checkerframework.framework.util.Contract.Precondition;
import org.checkerframework.framework.util.FieldInvariants;
import org.checkerframework.framework.util.JavaParserUtil;
import org.checkerframework.framework.util.StaticJavaParserUtil;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.framework.util.typeinference8.InferenceResult;
import org.checkerframework.framework.util.typeinference8.RecordPatternTypeInference;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.SwitchExpressionScanner;
import org.checkerframework.javacutil.SwitchExpressionScanner.FunctionalSwitchExpressionScanner;
import org.checkerframework.javacutil.SystemUtil;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TreeUtils.MemberReferenceKind;
import org.checkerframework.javacutil.TreeUtilsAfterJava17.CaseUtils;
import org.checkerframework.javacutil.TreeUtilsAfterJava17.DeconstructionPatternUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.ArrayMap;
import org.plumelib.util.ArraySet;
import org.plumelib.util.ArraysP;
import org.plumelib.util.CollectionsP;

/**
 * A {@link SourceVisitor} that performs assignment and pseudo-assignment checking, method
 * invocation checking, and assignability checking. The visitor visits every construct in a program,
 * not just types.
 *
 * <p>This implementation uses the {@link AnnotatedTypeFactory} implementation provided by an
 * associated {@link BaseTypeChecker}; its visitor methods will invoke this factory on parts of the
 * AST to determine the "annotated type" of an expression. Then, the visitor methods will check the
 * types in assignments and pseudo-assignments using {@link #commonAssignmentCheck}, which
 * ultimately calls the {@link TypeHierarchy#isSubtype} method and reports errors that violate
 * Java's rules of assignment.
 *
 * <p>Note that since this implementation only performs assignment and pseudo-assignment checking,
 * other rules for custom type systems must be added in subclasses (e.g., dereference checking in
 * the {@link org.checkerframework.checker.nullness.NullnessChecker} is implemented in the {@link
 * org.checkerframework.checker.nullness.NullnessChecker}'s {@link TreeScanner#visitMemberSelect}
 * method).
 *
 * <p>This implementation does the following checks:
 *
 * <ol>
 *   <li><b>Assignment and Pseudo-Assignment Check</b>: It verifies that any assignment type-checks,
 *       using the {@link TypeHierarchy#isSubtype} method. This includes method invocation and
 *       method overriding checks.
 *   <li><b>Type Validity Check</b>: It verifies that any user-supplied type is a valid type, using
 *       one of the {@code isValidUse} methods.
 *   <li><b>(Re-)Assignability Check</b>: It verifies that any assignment is valid, using the {@code
 *       Checker.isAssignable} method.
 * </ol>
 *
 * @see "JLS $4"
 * @see TypeHierarchy#isSubtype
 * @see AnnotatedTypeFactory
 */
public class BaseTypeVisitor<Factory extends GenericAnnotatedTypeFactory<?, ?, ?, ?>>
    extends SourceVisitor<Void, Void> {

  /** The {@link BaseTypeChecker} for error reporting. */
  protected final BaseTypeChecker checker;

  /** The factory to use for obtaining "parsed" versions of annotations. */
  protected final Factory atypeFactory;

  /** The qualifier hierarchy. */
  protected final QualifierHierarchy qualHierarchy;

  /** The Annotated Type Hierarchy. */
  protected final TypeHierarchy typeHierarchy;

  /** For obtaining line numbers in {@code -Ashowchecks} debugging output. */
  protected final SourcePositions positions;

  /** The element for java.util.Vector#copyInto. */
  private final ExecutableElement vectorCopyInto;

  /** The element for java.util.function.Function#apply. */
  final ExecutableElement functionApply;

  /** The type of java.util.Vector. */
  private final AnnotatedDeclaredType vectorType;

  /** The @java.lang.annotation.Target annotation. */
  protected final AnnotationMirror TARGET =
      AnnotationBuilder.fromClass(
          elements,
          Target.class,
          AnnotationBuilder.elementNamesValues("value", new ElementType[0]));

  /** The @{@link Deterministic} annotation. */
  protected final AnnotationMirror DETERMINISTIC =
      AnnotationBuilder.fromClass(elements, Deterministic.class);

  /** The @{@link SideEffectFree} annotation. */
  protected final AnnotationMirror SIDE_EFFECT_FREE =
      AnnotationBuilder.fromClass(elements, SideEffectFree.class);

  /** The @{@link Pure} annotation. */
  protected final AnnotationMirror PURE = AnnotationBuilder.fromClass(elements, Pure.class);

  /** The @{@link Impure} annotation. */
  protected final AnnotationMirror IMPURE = AnnotationBuilder.fromClass(elements, Impure.class);

  /** The {@code value} element/field of the @java.lang.annotation.Target annotation. */
  protected final ExecutableElement targetValueElement;

  /** The {@code when} element/field of the @Unused annotation. */
  protected final ExecutableElement unusedWhenElement;

  /** True if "-Ashowchecks" was passed on the command line. */
  protected final boolean showchecks;

  /** True if "-Ainfer" was passed on the command line. */
  final boolean infer;

  /** True if "-AsuggestPureMethods" or "-Ainfer" was passed on the command line. */
  private final boolean suggestPureMethods;

  /**
   * True if "-AcheckPurityAnnotations" or "-AsuggestPureMethods" or "-Ainfer" was passed on the
   * command line.
   */
  final boolean checkPurityAnnotations;

  /**
   * True if "-AcheckPurityAnnotations" itself was passed on the command line. Unlike {@link
   * #checkPurityAnnotations}, this is not implied by "-AsuggestPureMethods" or "-Ainfer".
   */
  final boolean checkPurityAnnotationsOption;

  /** True if "-AajavaChecks" was passed on the command line. */
  private final boolean ajavaChecks;

  /** True if "-AassumeSideEffectFree" or "-AassumePure" was passed on the command line. */
  private final boolean assumeSideEffectFree;

  /** True if "-AassumeDeterministic" or "-AassumePure" was passed on the command line. */
  private final boolean assumeDeterministic;

  /** True if "-AassumePureGetters" was passed on the command line. */
  public final boolean assumePureGetters;

  /** True if "-AcheckCastElementType" was passed on the command line. */
  private final boolean checkCastElementType;

  /** True if "-AwarnRedundantAnnotations" was passed on the command line. */
  protected final boolean warnRedundantAnnotations;

  /** The tree of the enclosing method that is currently being visited, if any. */
  protected @Nullable MethodTree methodTree = null;

  /**
   * The result of {@link #validateTypeOf} for each type cast, each array creation, and each class
   * instance creation in the current compilation unit that it has validated. Both {@link
   * #commonAssignmentCheck} and the visitor method for the expression ({@link #visitTypeCast},
   * {@link #visitNewArray}, or {@link #visitNewClass}) validate an expression that initializes or
   * is assigned to a variable. Reusing the result reports each error in the type that the
   * expression writes, such as a "type.argument" error, only once.
   */
  private final IdentityHashMap<Tree, Boolean> expressionValidity = new IdentityHashMap<>();

  /**
   * The number of seconds that typechecking must take for a single tree, to issue a "slow
   * typechecking" warning; default 45.
   */
  protected final long slowTypecheckingSeconds;

  /**
   * The tree of the most recent "slow typechecking" warning. This is used to avoid warning about
   * both a subtree and a supertree.
   */
  protected @Nullable Tree slowTypecheckingTree = null;

  /**
   * Creates a new BaseTypeVisitor.
   *
   * @param checker the type-checker associated with this visitor (for callbacks to {@link
   *     TypeHierarchy#isSubtype})
   */
  public BaseTypeVisitor(BaseTypeChecker checker) {
    this(checker, null);
  }

  /**
   * Creates a new BaseTypeVisitor.
   *
   * @param checker the type-checker associated with this visitor
   * @param typeFactory the type factory, or null. If null, this calls {@link #createTypeFactory}.
   */
  @SuppressWarnings("this-escape")
  protected BaseTypeVisitor(BaseTypeChecker checker, @Nullable Factory typeFactory) {
    super(checker);

    this.checker = checker;
    this.atypeFactory = typeFactory == null ? createTypeFactory() : typeFactory;
    this.qualHierarchy = atypeFactory.getQualifierHierarchy();
    this.typeHierarchy = atypeFactory.getTypeHierarchy();
    this.positions = trees.getSourcePositions();
    this.typeValidator = createTypeValidator();
    ProcessingEnvironment env = checker.getProcessingEnvironment();
    this.vectorCopyInto = TreeUtils.getMethod("java.util.Vector", "copyInto", 1, env);
    this.functionApply = TreeUtils.getMethod("java.util.function.Function", "apply", 1, env);
    this.vectorType =
        atypeFactory.fromElement(elements.getTypeElement(Vector.class.getCanonicalName()));
    targetValueElement = TreeUtils.getMethod(Target.class, "value", 0, env);
    unusedWhenElement = TreeUtils.getMethod(Unused.class, "when", 0, env);
    showchecks = checker.hasOption("showchecks");
    infer = checker.hasOption("infer");
    suggestPureMethods = checker.hasOption("suggestPureMethods") || infer;
    checkPurityAnnotationsOption = checker.hasOption("checkPurityAnnotations");
    checkPurityAnnotations = checkPurityAnnotationsOption || suggestPureMethods;
    boolean ajavaChecksOptions = checker.hasOption("ajavaChecks");
    if (ajavaChecksOptions) {
      // TODO: Make annotation insertion work for Java 21.
      String release = SystemUtil.getReleaseValue(env);
      release = release != null ? release : String.valueOf(SystemUtil.jreVersion);
      ajavaChecks = Integer.valueOf(release) < 21;
    } else {
      ajavaChecks = false;
    }
    assumeSideEffectFree =
        checker.hasOption("assumeSideEffectFree") || checker.hasOption("assumePure");
    assumeDeterministic =
        checker.hasOption("assumeDeterministic") || checker.hasOption("assumePure");
    assumePureGetters = checker.hasOption("assumePureGetters");
    checkCastElementType = checker.hasOption("checkCastElementType");
    warnRedundantAnnotations = checker.hasOption("warnRedundantAnnotations");
    // This construct is because `slowTypecheckingSeconds` is a final variable.
    long slowTypecheckingSecondsOption;
    try {
      slowTypecheckingSecondsOption =
          Integer.parseInt(checker.getOption("slowTypecheckingSeconds", "45"));
    } catch (NumberFormatException e) {
      slowTypecheckingSecondsOption = 45;
    }
    slowTypecheckingSeconds = slowTypecheckingSecondsOption;
  }

  /** An array containing just {@code BaseTypeChecker.class}. */
  private static final Class<?>[] baseTypeCheckerClassArray =
      new Class<?>[] {BaseTypeChecker.class};

  /**
   * Constructs an instance of the appropriate type factory for the implemented type system.
   *
   * <p>The default implementation uses the checker naming convention to create the appropriate type
   * factory. If no factory is found, it returns {@link BaseAnnotatedTypeFactory}. It reflectively
   * invokes the constructor that accepts this checker as its argument.
   *
   * <p>Subclasses have to override this method to create the appropriate type factory if they do
   * not follow the checker naming convention.
   *
   * @return the appropriate type factory
   */
  @SuppressWarnings({
    "unchecked", // unchecked cast to type variable
  })
  protected Factory createTypeFactory() {
    // Try to reflectively load the type factory.
    Class<?> checkerClass = checker.getClass();
    Object[] checkerArray = new Object[] {checker};
    while (checkerClass != BaseTypeChecker.class) {
      AnnotatedTypeFactory result =
          BaseTypeChecker.invokeConstructorFor(
              BaseTypeChecker.getRelatedClassName(checkerClass, "AnnotatedTypeFactory"),
              baseTypeCheckerClassArray,
              checkerArray);
      if (result != null) {
        return (Factory) result;
      }
      checkerClass = checkerClass.getSuperclass();
    }
    try {
      return (Factory) new BaseAnnotatedTypeFactory(checker);
    } catch (Throwable t) {
      throw new BugInCF(
          "Unexpected "
              + t.getClass().getSimpleName()
              + " when invoking BaseAnnotatedTypeFactory for checker "
              + checker.getClass().getSimpleName(),
          t);
    }
  }

  public final Factory getTypeFactory() {
    return atypeFactory;
  }

  /**
   * A public variant of {@link #createTypeFactory}. Only use this if you know what you are doing.
   *
   * @return the appropriate type factory
   */
  public Factory createTypeFactoryPublic() {
    return createTypeFactory();
  }

  // **********************************************************************
  // Responsible for updating the factory for the location (for performance)
  // **********************************************************************

  @Override
  public void setRoot(CompilationUnitTree newRoot) {
    atypeFactory.setRoot(newRoot);
    super.setRoot(newRoot);
    expressionValidity.clear();
    testJointJavacJavaParserVisitor();
    testAnnotationInsertion();
  }

  @Override
  public Void scan(@Nullable Tree tree, Void p) {
    if (tree == null) {
      return null;
    }
    if (getCurrentPath() != null) {
      this.atypeFactory.setVisitorTreePath(new TreePath(getCurrentPath(), tree));
    }
    if (TreeUtils.isDeconstructionPatternTree(tree)) {
      visitDeconstructionPattern21(tree, p);
    }
    return super.scan(tree, p);
  }

  /**
   * Type-checks a record pattern: reports an error if the type arguments of its type cannot be
   * inferred, and checks each nested type pattern whose type is written explicitly. Does not scan
   * the subtrees of the record pattern.
   *
   * @param deconstructionPatternTree a {@code DeconstructionPatternTree}, typed as {@code Tree} so
   *     that the Checker Framework compiles on JDK 17
   * @param p an unused parameter
   * @return null
   */
  public Void visitDeconstructionPattern21(Tree deconstructionPatternTree, Void p) {
    checkRecordPatternTypeInference(deconstructionPatternTree);
    checkNestedTypePatterns(deconstructionPatternTree);
    return null;
  }

  /**
   * Checks each type pattern that is a nested pattern of the record pattern {@code recordPattern}
   * and whose type is written explicitly (not {@code var}): the type of its binding variable must
   * be compatible with the type of the record component that the type pattern is matched against.
   *
   * <p>If the type pattern is unconditional for the type of the record component (JLS 14.30.3), the
   * pattern always matches, so the check is an assignment check. Otherwise, the check is the same
   * as for a type pattern in an {@code instanceof}.
   *
   * @param recordPattern a {@code DeconstructionPatternTree}
   */
  protected void checkNestedTypePatterns(Tree recordPattern) {
    // These two lists have the same length.
    List<? extends Tree> nestedPatterns =
        DeconstructionPatternUtils.getNestedPatterns(recordPattern);
    List<AnnotatedTypeMirror> componentTypes =
        atypeFactory.getRecordPatternComponentTypes(recordPattern);
    for (int i = 0; i < nestedPatterns.size(); i++) {
      if (!(nestedPatterns.get(i) instanceof BindingPatternTree bindingPattern)) {
        continue;
      }
      VariableTree variableTree = bindingPattern.getVariable();
      if (TreeUtils.isVariableTreeDeclaredUsingVar(variableTree)) {
        continue;
      }
      AnnotatedTypeMirror componentType = componentTypes.get(i);
      AnnotatedTypeMirror variableType = atypeFactory.getAnnotatedType(variableTree);
      if (atypeFactory.isUnconditionalNestedTypePattern(recordPattern, i)) {
        commonAssignmentCheck(variableType, componentType, bindingPattern, "assignment");
      } else {
        checkConditionalNestedTypePattern(bindingPattern, variableType, componentType);
      }
    }
  }

  /**
   * Reports a {@code nested.pattern.unsafe} warning if the type of the binding variable declared by
   * {@code bindingPattern} is not a safe downcast from {@code componentType}, as adjusted by {@link
   * #typeTestMatchedType}. In a hierarchy in which the type of the binding variable has a qualifier
   * parameter, the qualifiers must be invariant, as for a cast.
   *
   * @param bindingPattern a type pattern nested in a record pattern; must not be unconditional for
   *     the type of the record component that it is matched against
   * @param variableType the type of the binding variable declared by {@code bindingPattern}
   * @param componentType the type of the record component that {@code bindingPattern} is matched
   *     against
   */
  protected void checkConditionalNestedTypePattern(
      BindingPatternTree bindingPattern,
      AnnotatedTypeMirror variableType,
      AnnotatedTypeMirror componentType) {
    if (!isTypePatternSafe(variableType, typeTestMatchedType(componentType))) {
      checker.reportWarning(
          bindingPattern, "nested.pattern.unsafe", componentType, bindingPattern.getVariable());
    }
  }

  /**
   * Reports a {@code type.arguments.not.inferred} or {@code type.argument.inference.crashed} error
   * if the type arguments of the record pattern {@code recordPattern} cannot be inferred.
   *
   * @param recordPattern a {@code DeconstructionPatternTree}
   */
  protected void checkRecordPatternTypeInference(Tree recordPattern) {
    RecordPatternTypeInference.Failure failure =
        atypeFactory.getRecordPatternTypeInferenceFailure(recordPattern);
    if (failure != null) {
      checker.reportError(
          recordPattern,
          failure.crashed() ? "type.argument.inference.crashed" : "type.arguments.not.inferred",
          DeconstructionPatternUtils.getDeconstructor(recordPattern),
          failure.message());
    }
  }

  /**
   * Tests {@link org.checkerframework.framework.ajava.JointJavacJavaParserVisitor} if the checker
   * has the "ajavaChecks" option.
   *
   * <p>Parses the current source file with JavaParser and checks that the AST can be matched with
   * the Tree produced by javac. Crashes if not.
   *
   * <p>Subclasses can override this method to disable the test even if the "ajavaChecks" option is
   * provided.
   */
  @SuppressWarnings("removal") // getStartPosition(Tree) requires JDK 27
  protected void testJointJavacJavaParserVisitor() {
    if (root == null || !ajavaChecks) {
      return;
    }

    Map<Tree, com.github.javaparser.ast.Node> treePairs = new HashMap<>();
    try (InputStream reader = root.getSourceFile().openInputStream()) {
      CompilationUnit javaParserRoot = StaticJavaParserUtil.parseCompilationUnit(reader);
      JavaParserUtil.concatenateAddedStringLiterals(javaParserRoot);
      new JointVisitorWithDefaultAction() {
        @Override
        public void defaultJointAction(
            Tree javacTree, com.github.javaparser.ast.Node javaParserNode) {
          treePairs.put(javacTree, javaParserNode);
        }
      }.visitCompilationUnit(root, javaParserRoot);
      ExpectedTreesVisitor expectedTreesVisitor = new ExpectedTreesVisitor();
      expectedTreesVisitor.visitCompilationUnit(root, null);
      for (Tree expected : expectedTreesVisitor.getTrees()) {
        if (!treePairs.containsKey(expected)) {
          throw new BugInCF(
              "Javac tree not matched to JavaParser node: %s [%s @ %d], in file: %s",
              expected,
              expected.getClass(),
              positions.getStartPosition(root, expected),
              root.getSourceFile().getName());
        }
      }
    } catch (IOException e) {
      throw new BugInCF("Error reading Java source file", e);
    }
  }

  /**
   * Tests {@link org.checkerframework.framework.ajava.InsertAjavaAnnotations} if the checker has
   * the "ajavaChecks" option.
   *
   * <ol>
   *   <li>Parses the current file with JavaParser.
   *   <li>Removes all annotations.
   *   <li>Reinserts the annotations.
   *   <li>Throws an exception if the ASTs are not the same.
   * </ol>
   *
   * <p>Subclasses can override this method to disable the test even if the option is provided.
   */
  protected void testAnnotationInsertion() {
    if (root == null || !ajavaChecks) {
      return;
    }

    CompilationUnit originalAst;
    try (InputStream originalInputStream = root.getSourceFile().openInputStream()) {
      originalAst = StaticJavaParserUtil.parseCompilationUnit(originalInputStream);
    } catch (IOException e) {
      throw new BugInCF("Error while reading Java file: " + root.getSourceFile().toUri(), e);
    }

    CompilationUnit astWithoutAnnotations = originalAst.clone();
    JavaParserUtil.clearAnnotations(astWithoutAnnotations);
    String withoutAnnotations = new DefaultPrettyPrinter().print(astWithoutAnnotations);

    String withAnnotations;
    try (InputStream annotationInputStream = root.getSourceFile().openInputStream()) {
      withAnnotations =
          new InsertAjavaAnnotations(elements)
              .insertAnnotations(annotationInputStream, withoutAnnotations, System.lineSeparator());
    } catch (IOException e) {
      throw new BugInCF("Error while reading Java file: " + root.getSourceFile().toUri(), e);
    }

    CompilationUnit modifiedAst = null;
    try {
      modifiedAst = StaticJavaParserUtil.parseCompilationUnit(withAnnotations);
    } catch (ParseProblemException e) {
      throw new BugInCF("Failed to parse code after annotation insertion: " + withAnnotations, e);
    }

    AnnotationEqualityVisitor visitor = new AnnotationEqualityVisitor();
    originalAst.accept(visitor, modifiedAst);
    if (!visitor.getAnnotationsMatch()) {
      NodeWithAnnotations<?> node1 = visitor.getMismatchedNode1();
      NodeWithAnnotations<?> node2 = visitor.getMismatchedNode2();
      throw new BugInCF(
          String.join(
              System.lineSeparator(),
              "Sanity check of erasing then reinserting annotations produced a different AST.",
              "File: " + root.getSourceFile(),
              "Node class: " + node1.getClass().getSimpleName(),
              "Original node: " + oneLine(node1),
              "Node with annotations re-inserted: " + oneLine(node2),
              "Original annotations: " + node1.getAnnotations(),
              "Re-inserted annotations: " + node2.getAnnotations(),
              "Original AST:",
              originalAst.toString(),
              "Ast with annotations re-inserted: " + modifiedAst));
    }
  }

  /**
   * Replaces newlines in the printed representation by spaces.
   *
   * @param arg an object to format
   * @return the object's toString representation, on one line
   */
  private String oneLine(Object arg) {
    return arg.toString().replace(System.lineSeparator(), " ");
  }

  /**
   * Type-checks tree and skips classes specified by the skipDef option or by {@link
   * #shouldSkipClass}. Subclasses should override {@link #processClassTree(ClassTree)} instead of
   * this method.
   *
   * @param tree class to check
   * @param p null
   * @return null
   */
  @Override
  public final Void visitClass(ClassTree tree, Void p) {
    // To skip a class, do not "return super.visitClass(tree, p);" because that would recursively
    // call visitors on subtrees.
    if (checker.shouldSkipDefs(tree) || checker.shouldSkipFiles(tree)) {
      return null;
    }
    if (shouldSkipClass(tree)) {
      storeTypesOfSkippedClass(tree);
      return null;
    }

    // boilerplate
    long startMillis = System.currentTimeMillis();
    Tree startSlowTypeCheckingTree = slowTypecheckingTree;

    atypeFactory.preProcessClassTree(tree);

    TreePath preTreePath = atypeFactory.getVisitorTreePath();
    MethodTree preMT = methodTree;

    // Don't use atypeFactory.getPath, because that depends on the visitor path.
    atypeFactory.setVisitorTreePath(TreePath.getPath(root, tree));
    methodTree = null;

    try {
      processClassTree(tree);
      atypeFactory.postProcessClassTree(tree);
    } finally {
      atypeFactory.setVisitorTreePath(preTreePath);
      methodTree = preMT;
    }

    checkSlowTypechecking(tree, startSlowTypeCheckingTree, startMillis);

    return null;
  }

  /**
   * Stores the types and declaration annotations of the members of the given class, and of each
   * class within it, in their class files. Then, a client that is compiled against the class files
   * does not treat them as unchecked code.
   *
   * <p>This method does not call {@link AnnotatedTypeFactory#postProcessClassTree}, because that
   * method assumes that dataflow analysis has been performed on the class. For example, when {@code
   * -AlspTypeInfo} is passed, that method would crash on a postfix operation such as {@code i++}.
   *
   * @param tree a class for which {@link #shouldSkipClass} returns true
   */
  private void storeTypesOfSkippedClass(ClassTree tree) {
    TreePath preTreePath = atypeFactory.getVisitorTreePath();
    try {
      new TreePathScanner<Void, Void>() {
        @Override
        public Void visitClass(ClassTree classTree, Void p) {
          if (checker.shouldSkipDefs(classTree)) {
            return null;
          }
          super.visitClass(classTree, p);
          atypeFactory.setVisitorTreePath(getCurrentPath());
          TypesIntoElements.store(atypeFactory.getProcessingEnv(), atypeFactory, classTree);
          DeclarationsIntoElements.store(atypeFactory.getProcessingEnv(), atypeFactory, classTree);
          return null;
        }
      }.scan(TreePath.getPath(root, tree), null);
    } finally {
      atypeFactory.setVisitorTreePath(preTreePath);
    }
  }

  /**
   * Returns true if the checker should skip the given class, including its nested classes: it
   * should neither type-check the class nor perform dataflow analysis on it. Then, the type factory
   * still computes the types of trees in the class (for example, when another checker queries
   * them), but the types are not refined by dataflow analysis. The types of the class's members are
   * still stored in its class file.
   *
   * <p>This implementation returns false. A checker can override it, for example to skip a class in
   * which the checker can never issue a warning nor refine a type.
   *
   * @param tree a class
   * @return true if the checker should skip {@code tree}
   */
  protected boolean shouldSkipClass(ClassTree tree) {
    return false;
  }

  /**
   * Issues a warning if type-checking took too long.
   *
   * @param tree the tree being type-checked
   * @param startSlowTypeCheckingTree the value of {@link #slowTypecheckingTree}, when type-checking
   *     of {@code tree} began
   * @param startMillis the time when type-checking of {@code tree} began
   */
  final void checkSlowTypechecking(
      Tree tree, @FindDistinct Tree startSlowTypeCheckingTree, Long startMillis) {
    if (startSlowTypeCheckingTree == slowTypecheckingTree) {
      long timeMillis = System.currentTimeMillis() - startMillis;
      if (timeMillis > slowTypecheckingSeconds * 1000) {
        // No warning for extremely long source code.
        if (tree.toString().length() < 200000) {
          checker.reportWarning(tree, "slow.typechecking", timeMillis / 1000);
        }
        slowTypecheckingTree = tree;
      }
    }
  }

  /**
   * Type-checks classTree. Subclasses should override this method instead of {@link
   * #visitClass(ClassTree, Void)}.
   *
   * @param classTree class to check
   */
  public void processClassTree(ClassTree classTree) {
    checkFieldInvariantDeclarations(classTree);
    if (!TreeUtils.hasExplicitConstructor(classTree)) {
      checkDefaultConstructor(classTree);
    }

    AnnotatedDeclaredType classType = atypeFactory.getAnnotatedType(classTree);
    atypeFactory.getDependentTypesHelper().checkClassForErrorExpressions(classTree, classType);
    validateType(classTree, classType);

    Tree ext = classTree.getExtendsClause();
    if (ext != null) {
      AnnotatedTypeMirror superClass = atypeFactory.getTypeOfExtendsImplements(ext);
      validateType(ext, superClass);
    }

    List<? extends Tree> impls = classTree.getImplementsClause();
    if (impls != null) {
      for (Tree im : impls) {
        AnnotatedTypeMirror superInterface = atypeFactory.getTypeOfExtendsImplements(im);
        validateType(im, superInterface);
      }
    }

    warnInvalidPolymorphicQualifier(classTree);

    checkExtendsAndImplements(classTree);

    checkQualifierParameter(classTree);

    super.visitClass(classTree, null);
  }

  /**
   * A TreeScanner that issues an "invalid.polymorphic.qualifier" error for each {@link
   * AnnotationTree} that is a polymorphic qualifier. The second parameter is added to the error
   * message and should explain the location.
   */
  private final TreeScanner<Void, String> polyTreeScanner =
      new TreeScanner<Void, String>() {
        @Override
        public Void visitAnnotation(AnnotationTree annoTree, String location) {
          AnnotationMirror anno = TreeUtils.annotationFromAnnotationTree(annoTree);
          if (atypeFactory.isSupportedQualifier(anno)
              && qualHierarchy.isPolymorphicQualifier(anno)) {
            checker.reportError(annoTree, "invalid.polymorphic.qualifier", anno, location);
          }
          return super.visitAnnotation(annoTree, location);
        }
      };

  /**
   * Issues an "invalid.polymorphic.qualifier" error for all polymorphic annotations written on the
   * class declaration.
   *
   * @param classTree the class to check
   */
  protected void warnInvalidPolymorphicQualifier(ClassTree classTree) {
    if (TypesUtils.isAnonymous(TreeUtils.typeOf(classTree))) {
      // Anonymous class can have polymorphic annotations, so don't check them.
      return;
    }
    classTree.getModifiers().accept(polyTreeScanner, "in a class declaration");
    if (classTree.getExtendsClause() != null) {
      classTree.getExtendsClause().accept(polyTreeScanner, "in a class declaration");
    }
    for (Tree tree : classTree.getImplementsClause()) {
      tree.accept(polyTreeScanner, "in a class declaration");
    }
    for (Tree tree : classTree.getTypeParameters()) {
      tree.accept(polyTreeScanner, "in a class declaration");
    }
  }

  /**
   * Issues an "invalid.polymorphic.qualifier" error for all polymorphic annotations written on the
   * type parameter's declaration.
   *
   * @param typeParameterTrees the type parameters to check
   */
  protected void warnInvalidPolymorphicQualifier(
      List<? extends TypeParameterTree> typeParameterTrees) {
    for (Tree tree : typeParameterTrees) {
      tree.accept(polyTreeScanner, "in a type parameter");
    }
  }

  /**
   * Issues an error if {@code classTree} has polymorphic fields but is not annotated with
   * {@code @HasQualifierParameter}. Always issues a warning if the type of a static field is
   * annotated with a polymorphic qualifier.
   *
   * <p>Issues an error if {@code classTree} extends or implements a class/interface that has a
   * qualifier parameter, but this class does not.
   *
   * @param classTree the ClassTree to check for polymorphic fields
   */
  protected void checkQualifierParameter(ClassTree classTree) {
    // Set of polymorphic qualifiers for hierarchies that do not have a qualifier parameter and
    // therefore cannot appear on a field.
    AnnotationMirrorSet illegalOnFieldsPolyQual = new AnnotationMirrorSet();
    // Set of polymorphic annotations for all hierarchies
    AnnotationMirrorSet polys = new AnnotationMirrorSet();
    TypeElement classElement = TreeUtils.elementFromDeclaration(classTree);
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      AnnotationMirror poly = qualHierarchy.getPolymorphicAnnotation(top);
      if (poly != null) {
        polys.add(poly);
      }
      // else {
      // If there is no polymorphic qualifier in the hierarchy, it could still have a
      // @HasQualifierParameter that must be checked.
      // }

      if (!atypeFactory.hasExplicitQualifierParameterInHierarchy(classElement, top)
          && atypeFactory.getDeclAnnotation(classElement, HasQualifierParameter.class) != null) {
        // The argument to a @HasQualifierParameter annotation must be the top type in the
        // type system.
        checker.reportError(classTree, "invalid.qual.param", top);
        break;
      }

      if (atypeFactory.hasExplicitQualifierParameterInHierarchy(classElement, top)
          && atypeFactory.hasExplicitNoQualifierParameterInHierarchy(classElement, top)) {
        checker.reportError(classTree, "conflicting.qual.param", top);
      }

      if (atypeFactory.hasQualifierParameterInHierarchy(classElement, top)) {
        continue;
      }

      if (poly != null) {
        illegalOnFieldsPolyQual.add(poly);
      }
      Element extendsEle = TypesUtils.getTypeElement(classElement.getSuperclass());
      if (extendsEle != null && atypeFactory.hasQualifierParameterInHierarchy(extendsEle, top)) {
        checker.reportError(classTree, "missing.has.qual.param", top);
      } else {
        for (TypeMirror interfaceType : classElement.getInterfaces()) {
          Element interfaceEle = TypesUtils.getTypeElement(interfaceType);
          if (atypeFactory.hasQualifierParameterInHierarchy(interfaceEle, top)) {
            checker.reportError(classTree, "missing.has.qual.param", top);
            break; // only issue error once
          }
        }
      }
    }

    for (Tree mem : classTree.getMembers()) {
      if (mem instanceof VariableTree memVt) {
        AnnotatedTypeMirror fieldType = atypeFactory.getAnnotatedType(mem);
        List<DiagMessage> hasInvalidPoly;
        if (ElementUtils.isStatic(TreeUtils.elementFromDeclaration(memVt))) {
          // A polymorphic qualifier is not allowed on a static field even if the class
          // has a qualifier parameter.
          hasInvalidPoly = hasInvalidPolyScanner.visit(fieldType, polys);
        } else {
          hasInvalidPoly = hasInvalidPolyScanner.visit(fieldType, illegalOnFieldsPolyQual);
        }
        for (DiagMessage dm : hasInvalidPoly) {
          checker.report(mem, dm);
        }
      }
    }
  }

  /**
   * A scanner that, given a set of polymorphic qualifiers, returns a list of errors reporting a use
   * of one of the polymorphic qualifiers.
   */
  private final HasInvalidPolyScanner hasInvalidPolyScanner = new HasInvalidPolyScanner();

  /**
   * A scanner that, given a set of polymorphic qualifiers, returns a list of errors reporting a use
   * of one of the polymorphic qualifiers.
   */
  static final class HasInvalidPolyScanner
      extends SimpleAnnotatedTypeScanner<List<DiagMessage>, AnnotationMirrorSet> {

    /** Creates a HasInvalidPolyScanner. */
    private HasInvalidPolyScanner() {
      super(DiagMessage::mergeLists, Collections.emptyList());
    }

    @Override
    protected List<DiagMessage> defaultAction(AnnotatedTypeMirror type, AnnotationMirrorSet polys) {
      if (type == null) {
        return Collections.emptyList();
      }

      for (AnnotationMirror poly : polys) {
        if (type.hasPrimaryAnnotationRelaxed(poly)) {
          return Collections.singletonList(
              DiagMessage.error("invalid.polymorphic.qualifier.use", poly));
        }
      }
      return Collections.emptyList();
    }
  }

  /**
   * In {@code @A class X extends @B Y implements @C Z {}}, enforces that {@code @A} must be a
   * subtype of {@code @B} and {@code @C}.
   *
   * <p>Also validates the types of the extends and implements clauses.
   *
   * @param classTree class tree to check
   */
  protected void checkExtendsAndImplements(ClassTree classTree) {
    if (TypesUtils.isAnonymous(TreeUtils.typeOf(classTree))) {
      // Don't check extends clause on anonymous classes.
      return;
    }
    if (classTree.getExtendsClause() == null && classTree.getImplementsClause().isEmpty()) {
      // Nothing to do
      return;
    }

    TypeMirror classType = TreeUtils.typeOf(classTree);
    AnnotationMirrorSet classBounds = atypeFactory.getTypeDeclarationBounds(classType);
    // No explicitly-written extends clause, as in "class X {}", is equivalent to writing "class
    // X extends @Top Object {}", so there is no need to do any subtype checking.
    if (classTree.getExtendsClause() != null) {
      Tree superClause = classTree.getExtendsClause();
      checkExtendsOrImplements(superClause, classBounds, classType, true);
    }
    // Do the same check as above for implements clauses.
    for (Tree superClause : classTree.getImplementsClause()) {
      checkExtendsOrImplements(superClause, classBounds, classType, false);
    }
  }

  /**
   * Helper for {@link #checkExtendsAndImplements} that checks one extends or implements clause.
   *
   * @param superClause an extends or implements clause
   * @param classBounds the type declaration's bounds to check for consistency with {@code
   *     superClause}
   * @param classType the type being declared
   * @param isExtends true for an extends clause, false for an implements clause
   */
  protected void checkExtendsOrImplements(
      Tree superClause, AnnotationMirrorSet classBounds, TypeMirror classType, boolean isExtends) {
    AnnotatedTypeMirror superType = atypeFactory.getTypeOfExtendsImplements(superClause);
    TypeMirror superTM = superType.getUnderlyingType();
    for (AnnotationMirror classAnno : classBounds) {
      AnnotationMirror superAnno = superType.getPrimaryAnnotationInHierarchy(classAnno);
      if (!qualHierarchy.isSubtypeShallow(classAnno, classType, superAnno, superTM)) {
        checker.reportError(
            superClause,
            (isExtends
                ? "declaration.inconsistent.with.extends.clause"
                : "declaration.inconsistent.with.implements.clause"),
            classAnno,
            superAnno);
      }
    }
  }

  /**
   * Checks that the field invariant declaration annotations meet the following requirements:
   *
   * <ol>
   *   <!-- The item numbering is referred to in the body of the method.-->
   *   <li value="1">If the superclass of {@code classTree} has a field invariant, then the field
   *                 invariant for {@code classTree} must include all the fields in the superclass
   *                 invariant and those fields' annotations must be a subtype of (or equal to) the
   *                 annotations for those fields in the superclass.
   *   <li value="2">The fields in the invariant must be a.) final and b.) declared in a superclass
   *                 of {@code classTree}.
   *   <li value="3">The qualifier for each field must be a subtype of the annotation on the
   *                 declaration of that field.
   *   <li value="4">The field invariant has an equal number of fields and qualifiers, or it has one
   *                 qualifier and at least one field.
   * </ol>
   *
   * @param classTree class that might have a field invariant
   * @checker_framework.manual #field-invariants Field invariants
   */
  protected void checkFieldInvariantDeclarations(ClassTree classTree) {
    TypeElement elt = TreeUtils.elementFromDeclaration(classTree);
    FieldInvariants invariants = atypeFactory.getFieldInvariants(elt);
    if (invariants == null) {
      // No invariants to check
      return;
    }

    // Where to issue an error, if any.
    Tree errorTree =
        atypeFactory.getFieldInvariantAnnotationTree(classTree.getModifiers().getAnnotations());
    if (errorTree == null) {
      // If the annotation was inherited, then there is no annotation tree, so issue the
      // error on the class.
      errorTree = classTree;
    }

    // Checks #4 (see method Javadoc)
    if (!invariants.isWellFormed()) {
      checker.reportError(errorTree, "field.invariant.not.wellformed");
      return;
    }

    TypeMirror superClass = elt.getSuperclass();
    List<String> fieldsNotFound = new ArrayList<>(invariants.getFields());
    Set<VariableElement> fieldElts =
        ElementUtils.findFieldsInTypeOrSuperType(superClass, fieldsNotFound);

    // Checks that fields are declared in super class. (#2b)
    if (!fieldsNotFound.isEmpty()) {
      String notFoundString = String.join(", ", fieldsNotFound);
      checker.reportError(errorTree, "field.invariant.not.found", notFoundString);
    }

    FieldInvariants superInvar =
        atypeFactory.getFieldInvariants(TypesUtils.getTypeElement(superClass));
    if (superInvar != null) {
      // Checks #3 (see method Javadoc)
      DiagMessage superError = invariants.isStrongerThan(superInvar);
      if (superError != null) {
        checker.report(errorTree, superError);
      }
    }

    List<String> notFinal = new ArrayList<>(fieldElts.size());
    for (VariableElement field : fieldElts) {
      String fieldName = field.getSimpleName().toString();
      if (!ElementUtils.isFinal(field)) {
        notFinal.add(fieldName);
      }
      AnnotatedTypeMirror fieldType = atypeFactory.getAnnotatedType(field);

      List<AnnotationMirror> annos = invariants.getQualifiersFor(field.getSimpleName());
      for (AnnotationMirror invariantAnno : annos) {
        AnnotationMirror declaredAnno = fieldType.getAnnotationInHierarchy(invariantAnno);
        if (declaredAnno == null) {
          // invariant anno isn't in this hierarchy
          continue;
        }

        if (!typeHierarchy.isSubtypeShallowEffective(invariantAnno, fieldType)) {
          // Checks #3
          checker.reportError(
              errorTree, "field.invariant.not.subtype", fieldName, invariantAnno, declaredAnno);
        }
      }
    }

    // Checks #2a
    if (!notFinal.isEmpty()) {
      String notFinalString = String.join(", ", notFinal);
      checker.reportError(errorTree, "field.invariant.not.final", notFinalString);
    }
  }

  /**
   * Checks the default constructor.
   *
   * @param tree a class declaration
   */
  protected void checkDefaultConstructor(ClassTree tree) {}

  /**
   * Checks that the method or constructor obeys override and subtype rules to all overridden
   * methods. (Uses the pseudo-assignment logic to do so.)
   *
   * <p>The override rule specifies that a method, m1, can override a method m2 only if:
   *
   * <ul>
   *   <li>m1 return type is a subtype of m2
   *   <li>m1 receiver type is a supertype of m2
   *   <li>m1 parameters are supertypes of corresponding m2 parameters
   * </ul>
   *
   * Also, it issues a "missing.this" error for annotated receivers of static methods.
   */
  @Override
  public final Void visitMethod(MethodTree tree, Void p) {
    ClassTree enclosingClass = TreePathUtil.enclosingClass(getCurrentPath());
    if (checker.shouldSkipDefs(enclosingClass, tree)) {
      return null;
    }
    processMethodTree("<unknown from visitMethod>", tree);
    return null;
  }

  /**
   * Type-checks {@code tree}. Subclasses should override this method instead of {@link
   * #visitMethod(MethodTree, Void)}.
   *
   * @param className the class that contains the method, for diagnostics only
   * @param tree the method to type-check
   */
  public void processMethodTree(String className, MethodTree tree) {

    // boilerplate
    long startMillis = System.currentTimeMillis();
    Tree startSlowTypeCheckingTree = slowTypecheckingTree;

    // We copy the result from getAnnotatedType to ensure that circular types (e.g. K extends
    // Comparable<K>) are represented by circular AnnotatedTypeMirrors, which avoids problems
    // with later checks.
    // TODO: Find a cleaner way to ensure circular AnnotatedTypeMirrors.
    AnnotatedExecutableType methodType = atypeFactory.getAnnotatedType(tree).deepCopy();
    MethodTree preMT = methodTree;
    methodTree = tree;
    ExecutableElement methodElement = TreeUtils.elementFromDeclaration(tree);

    ModifiersTree modifiers = tree.getModifiers();
    warnAboutTypeAnnotationsTooEarly(tree, modifiers);

    Tree returnType = tree.getReturnType();
    if (returnType != null) {
      visitAnnotatedType(modifiers.getAnnotations(), returnType);
      warnRedundantAnnotations(returnType, methodType.getReturnType());
    } else if (TreeUtils.isConstructor(tree)) {
      maybeReportAnnoOnIrrelevant(
          modifiers, methodType.getReturnType().getUnderlyingType(), modifiers.getAnnotations());
    }

    try {
      if (TreeUtils.isAnonymousConstructor(tree)) {
        // We shouldn't dig deeper
        return;
      }

      if (TreeUtils.isConstructor(tree)) {
        checkConstructorResult(methodType, methodElement);
      }

      checkPurityAnnotations(tree);
      checkSideEffectsOnlyExpressions(tree, methodElement);

      // Passing the whole method/constructor validates the return type
      validateTypeOf(tree);

      // Validate types in throws clauses
      for (ExpressionTree thr : tree.getThrows()) {
        validateTypeOf(thr);
      }

      atypeFactory.getDependentTypesHelper().checkMethodForErrorExpressions(tree, methodType);

      // Check method overrides
      AnnotatedDeclaredType enclosingType =
          (AnnotatedDeclaredType)
              atypeFactory.getAnnotatedType(methodElement.getEnclosingElement());

      // Find which methods this method overrides
      Map<AnnotatedDeclaredType, ExecutableElement> overriddenMethods =
          AnnotatedTypes.overriddenMethods(elements, atypeFactory, methodElement);
      for (Map.Entry<AnnotatedDeclaredType, ExecutableElement> pair :
          overriddenMethods.entrySet()) {
        AnnotatedDeclaredType overriddenType = pair.getKey();
        ExecutableElement overriddenMethodElt = pair.getValue();
        AnnotatedExecutableType overriddenMethodType =
            AnnotatedTypes.asMemberOf(types, atypeFactory, overriddenType, overriddenMethodElt);
        if (!checkOverride(tree, enclosingType, overriddenMethodType, overriddenType)) {
          // Stop at the first mismatch; this makes a difference only if
          // -Awarns is passed, in which case multiple warnings might be raised on
          // the same method, not adding any value. See Issue 373.
          break;
        }
      }

      // Check well-formedness of pre/postcondition
      boolean abstractMethod =
          methodElement.getModifiers().contains(Modifier.ABSTRACT)
              || methodElement.getModifiers().contains(Modifier.NATIVE);

      List<String> formalParamNames =
          CollectionsP.mapList(
              (VariableTree param) -> param.getName().toString(), tree.getParameters());
      checkContractsAtMethodDeclaration(tree, methodElement, formalParamNames, abstractMethod);

      // Infer postconditions
      if (shouldPerformContractInference()) {
        assert ElementUtils.isElementFromSourceCode(methodElement);

        // TODO: Infer conditional postconditions too.
        CFAbstractStore<?, ?> store = atypeFactory.getRegularExitStore(tree);
        // The store is null if the method has no normal exit, for example if its body is a
        // throw statement.
        if (store != null) {
          atypeFactory
              .getWholeProgramInference()
              .updateContracts(className, Analysis.BeforeOrAfter.AFTER, methodElement, store);
        }
      }

      warnInvalidPolymorphicQualifier(tree.getTypeParameters());

      super.visitMethod(tree, null);
    } finally {
      methodTree = preMT;
    }

    checkSlowTypechecking(tree, startSlowTypeCheckingTree, startMillis);
  }

  /**
   * Returns true if Whole Program Inference should attempt to infer contract annotations.
   * Typically, the result is true whenever WPI is enabled, but this method exists to allow
   * subclasses to customize that behavior.
   *
   * @return true if contract inference should be performed, false if it should be disabled (even
   *     when WPI is enabled)
   */
  protected boolean shouldPerformContractInference() {
    return atypeFactory.getWholeProgramInference() != null;
  }

  /**
   * Returns the purity of the code of a method or lambda, for the purpose of inferring or
   * suggesting a purity annotation. Unlike type-checking, inference does not apply the {@code
   * -Aassume*} command-line options: an inferred or suggested annotation outlives the command line
   * that produced it, and would be trusted by a later run that makes no such assumption.
   *
   * @param code the paths to the code that runs as part of the method or lambda: its body and, for
   *     a constructor, the instance initializers it runs; empty if the method has no body
   * @param enclosingMethod the method declaration that lexically encloses {@code code}, or null if
   *     none does
   * @return the purity of {@code code}, ignoring the {@code -Aassume*} command-line options
   */
  private PurityResult purityForInference(
      List<TreePath> code, @Nullable MethodTree enclosingMethod) {
    return code.isEmpty()
        ? new PurityResult()
        : PurityChecker.checkPurity(
            code,
            atypeFactory,
            enclosingMethod,
            atypeFactory.getProcessingEnv(),
            false,
            false,
            false);
  }

  /**
   * Checks method purity if needed. The purity annotations of an overridden method are inherited,
   * so this checks an overriding method against the purity annotations of the methods it overrides,
   * even if it has no purity annotation of its own.
   *
   * <p>If the method {@code tree} is annotated with {@link SideEffectsOnly}, checks that the method
   * side-effects only the specified expressions.
   *
   * @param tree the method tree to check
   */
  protected void checkPurityAnnotations(MethodTree tree) {

    EnumSet<PurityKind> purityKinds = PurityUtils.getPurityKinds(atypeFactory, tree);

    ExecutableElement methodDeclElem = TreeUtils.elementFromDeclaration(tree);
    assert methodDeclElem != null
        : "@AssumeAssertion(nullness): a method being visited has an element";
    // The `@SideEffectsOnly` expressions that apply to the method, which the method may inherit
    // rather than declare.  `purityKinds` does not account for an inherited `@SideEffectsOnly`,
    // because `@SideEffectsOnly` is not inherited as an annotation; see
    // `AnnotatedTypeFactory.getSideEffectsOnlyExpressionMap`.
    Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
        atypeFactory.getSideEffectsOnlyExpressionMap(methodDeclElem);

    // If the method is already @Pure, there is nothing to suggest.
    boolean needToSuggest =
        suggestPureMethods
            && !(purityKinds.contains(PurityKind.SIDE_EFFECT_FREE)
                && purityKinds.contains(PurityKind.DETERMINISTIC));
    boolean needToCheck =
        checkPurityAnnotations && (!purityKinds.isEmpty() || seOnlyExpressionStrings != null);

    if (!needToSuggest && !needToCheck) {
      // There is no work to do.
      return;
    }

    if (isExplicitlySideEffectFreeAndDeterministic(tree)) {
      checker.reportWarningOnce(tree, "purity.effectively.pure", tree.getName());
    }

    // check "no" purity
    boolean isDeterministic = purityKinds.contains(PurityKind.DETERMINISTIC);
    if (isDeterministic) {
      // @Deterministic makes no sense for a void method or constructor
      if (TreeUtils.isConstructor(tree)) {
        checker.reportWarningOnce(tree, "purity.deterministic.constructor");
      } else if (TreeUtils.isVoidReturn(tree)) {
        checker.reportWarningOnce(tree, "purity.deterministic.void.method");
      }
    }

    // PurityChecker computes only PurityKind.SIDE_EFFECT_FREE and PurityKind.DETERMINISTIC, so
    // running it is pointless for a method whose only purity annotation is @SideEffectsOnly.
    boolean needPurityResult =
        purityKinds.contains(PurityKind.SIDE_EFFECT_FREE)
            || purityKinds.contains(PurityKind.DETERMINISTIC);

    TreePath body = atypeFactory.getPath(tree.getBody());
    // The code whose purity determines the method's purity.  A constructor that delegates to
    // another constructor of the same class is checked at its call to it, like any other method
    // call, so the instance initializers are included only for a constructor that runs them.
    List<TreePath> toCheck = new ArrayList<>(2);
    if (body != null) {
      toCheck.add(body);
      if (TreeUtils.isConstructor(tree)) {
        toCheck.addAll(TreePathUtil.getInstanceInitializersRunBy(tree, body));
      }
    }
    if (needToCheck && needPurityResult) {
      PurityResult r =
          toCheck.isEmpty()
              ? new PurityResult()
              : PurityChecker.checkPurity(
                  toCheck,
                  atypeFactory,
                  tree,
                  atypeFactory.getProcessingEnv(),
                  assumeSideEffectFree,
                  assumeDeterministic,
                  assumePureGetters);
      if (!r.isPure(purityKinds)) {
        reportPurityErrors(r, purityKinds);
      }
    }

    if (suggestPureMethods && !TreeUtils.isSynthetic(tree)) {
      // Issue a warning if the method is pure, but not annotated as such.
      EnumSet<PurityKind> additionalKinds = purityForInference(toCheck, tree).getKinds().clone();
      if (!infer) {
        // During WPI, propagate all purity kinds, even those that are already
        // present (because they were inferred in a previous WPI round).
        additionalKinds.removeAll(purityKinds);
      }
      if (TreeUtils.isConstructor(tree) || TreeUtils.isVoidReturn(tree)) {
        additionalKinds.remove(PurityKind.DETERMINISTIC);
      }
      if (infer) {
        WholeProgramInference wpi = atypeFactory.getWholeProgramInference();
        ExecutableElement methodElt = TreeUtils.elementFromDeclaration(tree);
        if (wpi == null || methodElt == null) {
          throw new BugInCF("No WPI or no element while inferring purity of " + tree);
        }
        // Do not infer a kind that would newly constrain the arguments at call sites.
        additionalKinds = kindsSafeToInfer(methodElt, additionalKinds);
        inferPurityAnno(additionalKinds, wpi, methodElt);
        // The purity of overridden methods is impacted by the purity of this method. If
        // a superclass method is pure, but an implementation in a subclass is not, WPI
        // ought to treat **neither** as pure. The purity kind of the superclass method
        // is the LUB of its own purity and the purity of all the methods that override
        // it. Logically, this rule is the same as the WPI rule for overrides, but
        // purity isn't a type system and therefore must be special-cased.
        Set<? extends ExecutableElement> overriddenMethods =
            ElementUtils.getOverriddenMethods(methodElt, types);
        for (ExecutableElement overriddenElt : overriddenMethods) {
          // A call to the overridden method may pass an argument that a call to this method may
          // not, so the kinds that are safe to infer depend on the method.
          inferPurityAnno(kindsSafeToInfer(overriddenElt, additionalKinds), wpi, overriddenElt);
        }
      } else if (additionalKinds.isEmpty()) {
        // No need to suggest @Impure, since it is equivalent to no annotation.
      } else {
        boolean isSef = additionalKinds.contains(PurityKind.SIDE_EFFECT_FREE);
        boolean isDet = additionalKinds.contains(PurityKind.DETERMINISTIC);
        if (isSef && isDet) {
          checker.reportWarningOnce(tree, "purity.more.pure", tree.getName());
        } else if (isSef) {
          checker.reportWarningOnce(tree, "purity.more.sideeffectfree", tree.getName());
        } else if (isDet) {
          checker.reportWarningOnce(tree, "purity.more.deterministic", tree.getName());
        } else {
          throw new BugInCF("Unexpected purity kind in " + additionalKinds);
        }
      }
    }

    checkSideEffectsOnlyAnnotation(tree, methodDeclElem, seOnlyExpressionStrings, body);
  }

  /**
   * Verifies the {@code @SideEffectsOnly} annotation that applies to {@code tree}, which {@code
   * tree} might inherit rather than declare: that it does not conflict with a {@code @Pure} or
   * {@code @SideEffectFree} annotation, that its expressions are non-empty and deterministic, and
   * that the method body side-effects only those expressions.
   *
   * @param tree the method tree to check
   * @param methodDeclElem the element for {@code tree}
   * @param seOnlyExpressionStrings the {@code @SideEffectsOnly} expressions that apply to {@code
   *     tree}, indexed by the method whose declaration contains them; null if no
   *     {@code @SideEffectsOnly} annotation applies to {@code tree}
   * @param body the path to the body of {@code tree}, or null if {@code tree} has no body
   */
  protected void checkSideEffectsOnlyAnnotation(
      MethodTree tree,
      ExecutableElement methodDeclElem,
      @Nullable Map<ExecutableElement, List<String>> seOnlyExpressionStrings,
      @Nullable TreePath body) {
    if (!checkPurityAnnotationsOption) {
      // This method verifies a @SideEffectsOnly annotation against the method body, which happens
      // only when -AcheckPurityAnnotations was itself supplied.  Control can reach here without it,
      // because issuing a purity suggestion does not require it.
      return;
    }

    if (seOnlyExpressionStrings == null) {
      return;
    }
    AnnotationMirror seOnlyAnnotation =
        atypeFactory.getDeclAnnotation(methodDeclElem, SideEffectsOnly.class);

    AnnotationMirror pureOrSideEffectFreeAnnotation =
        getPureOrSideEffectFreeAnnotation(methodDeclElem);
    if (pureOrSideEffectFreeAnnotation != null) {
      // It is an error if a @SideEffectsOnly annotation is *written* together with a @Pure or
      // @SideEffectFree annotation.  It is not necessarily an error if one of the two is inherited.
      // A method may inherit one of @Pure and @SideEffectFree and write the other, so look for a
      // written one rather than testing whether `pureOrSideEffectFreeAnnotation` is written.
      if (seOnlyAnnotation != null
          && atypeFactory.isDeclAnnotationWrittenOn(methodDeclElem, seOnlyAnnotation)) {
        AnnotationMirror writtenPureOrSideEffectFreeAnnotation =
            getWrittenPureOrSideEffectFreeAnnotation(methodDeclElem);
        if (writtenPureOrSideEffectFreeAnnotation != null) {
          checker.reportErrorOnce(
              tree,
              "purity.annotation.conflict",
              tree.getName(),
              writtenPureOrSideEffectFreeAnnotation);
        }
      }
      // Either way, there is nothing more to do: @Pure and @SideEffectFree are stronger than
      // @SideEffectsOnly, and the purity check above has already verified them.
      return;
    }

    if (seOnlyAnnotation != null
        && atypeFactory.getSideEffectsOnlyExpressions(seOnlyAnnotation).isEmpty()) {
      checker.reportErrorOnce(tree, "purity.empty.sideeffectsonly");
      return;
    }

    List<JavaExpression> seOnlyExpressions = new ArrayList<>();
    for (Map.Entry<ExecutableElement, List<String>> entry : seOnlyExpressionStrings.entrySet()) {
      // The method whose `@SideEffectsOnly` annotation contains the expressions.  It is the method
      // being checked, unless that method inherits the annotation.
      ExecutableElement declaringMethod = entry.getKey();
      for (String st : entry.getValue()) {
        try {
          // An expression is parsed in the scope of the method that declares it, which is not
          // necessarily the scope of `tree`.
          JavaExpression exprJe =
              StringToJavaExpression.atMethodDecl(st, declaringMethod, checker).atMethodBody(tree);
          if (!PurityUtils.isPure(atypeFactory, exprJe)) {
            // Two evaluations of an impure expression may denote different locations or values.
            checker.reportErrorOnce(tree, "purity.impure.sideeffectsonly", st);
            return;
          }
          checkSideEffectsOnlyParametersAreEffectivelyFinal(tree, exprJe, st, declaringMethod);
          seOnlyExpressions.add(exprJe);
        } catch (JavaExpressionParseException ex) {
          // This diagnostic is about parsing the expression in order to check the method body
          // against it, so it is distinct from the one that
          // `checkSideEffectsOnlyExpressions(MethodTree, ExecutableElement)` issues about the
          // annotation itself.  Every checker of a compound checker performs this check, so
          // report the error only once.
          checker.reportOnce(getCurrentPath(), sideEffectsOnlyParseError(ex, declaringMethod, st));
          return;
        }
      }
    }

    if (body != null) {
      DisallowedSideEffects.checkSideEffectsOnly(
          body, seOnlyExpressions, checker, tree, assumeSideEffectFree, assumePureGetters);
    }
  }

  /**
   * Reports an error for each parameter that the given {@code @SideEffectsOnly} expression names
   * and that is not effectively final.
   *
   * <p>An expression such as {@code #1} permits effects on the caller's argument, and the body is
   * checked as if the parameter holds that argument throughout the body. Reassigning the parameter
   * would make it denote another object, whose modification the expression does not permit.
   *
   * @param tree a method declaration or a lambda expression, whose body is checked against {@code
   *     seOnlyExpression}
   * @param seOnlyExpression a {@code @SideEffectsOnly} expression, in which each parameter is a
   *     parameter of {@code tree}
   * @param seOnlyString the text of {@code seOnlyExpression} in the annotation, such as {@code
   *     "#1"}; used for diagnostics
   * @param declaringMethod the method whose {@code @SideEffectsOnly} annotation contains {@code
   *     seOnlyString}; used for diagnostics
   */
  private void checkSideEffectsOnlyParametersAreEffectivelyFinal(
      Tree tree,
      JavaExpression seOnlyExpression,
      String seOnlyString,
      ExecutableElement declaringMethod) {
    Set<Element> parameters = new ArraySet<>(2);
    findParameters.scan(seOnlyExpression, parameters);
    for (Element parameter : parameters) {
      if (!ElementUtils.isEffectivelyFinal(parameter)) {
        // Every checker of a compound checker performs this check, so report the error only once.
        checker.reportErrorOnce(
            tree,
            "purity.reassigned.sideeffectsonly",
            parameter.getSimpleName(),
            seOnlyString,
            ElementUtils.getSimpleDescription(declaringMethod));
      }
    }
  }

  /**
   * Returns either the {@link Pure} or {@link SideEffectFree} annotation (in that order) if either
   * appears on the given method declaration; otherwise, returns null.
   *
   * <p>This intentionally does not return a {@link SideEffectsOnly} annotation.
   *
   * @param methodDeclaration the method declaration
   * @return either the {@link Pure} or {@link SideEffectFree} annotation (in that order) if either
   *     appears on the given method declaration, or null
   */
  private @Nullable AnnotationMirror getPureOrSideEffectFreeAnnotation(Element methodDeclaration) {
    AnnotationMirror pureAnnotation = atypeFactory.getDeclAnnotation(methodDeclaration, Pure.class);
    if (pureAnnotation != null) {
      return pureAnnotation;
    }
    return atypeFactory.getDeclAnnotation(methodDeclaration, SideEffectFree.class);
  }

  /**
   * Returns either the {@link Pure} or {@link SideEffectFree} annotation (in that order) if either
   * is <em>written</em> on the given method declaration -- either in source code or in an
   * annotation file -- rather than being inherited; otherwise, returns null.
   *
   * <p>This differs from {@link #getPureOrSideEffectFreeAnnotation} in more than the writtenness
   * test: a method can inherit one of the two annotations and write the other, so it is not enough
   * to test whether that method's result is written on the method declaration.
   *
   * @param methodDeclaration the method declaration
   * @return either the {@link Pure} or {@link SideEffectFree} annotation (in that order) if either
   *     is written on the given method declaration, or null
   */
  private @Nullable AnnotationMirror getWrittenPureOrSideEffectFreeAnnotation(
      Element methodDeclaration) {
    AnnotationMirror pureAnnotation = atypeFactory.getDeclAnnotation(methodDeclaration, Pure.class);
    if (pureAnnotation != null
        && atypeFactory.isDeclAnnotationWrittenOn(methodDeclaration, pureAnnotation)) {
      return pureAnnotation;
    }
    AnnotationMirror sideEffectFreeAnnotation =
        atypeFactory.getDeclAnnotation(methodDeclaration, SideEffectFree.class);
    if (sideEffectFreeAnnotation != null
        && atypeFactory.isDeclAnnotationWrittenOn(methodDeclaration, sideEffectFreeAnnotation)) {
      return sideEffectFreeAnnotation;
    }
    return null;
  }

  /**
   * Returns a diagnostic message for an annotation expression that cannot be parsed, describing
   * where the expression appears in addition to why it cannot be parsed.
   *
   * <p>The message for {@code messageKey} takes {@code contextArgs} followed by the arguments of
   * the parse failure, so the description precedes the explanation of the failure.
   *
   * @param ex the parse failure
   * @param messageKey a message key whose message describes where the expression appears
   * @param contextArgs the arguments to {@code messageKey} that precede those of {@code ex}
   * @return a diagnostic message about the unparseable expression
   */
  private static DiagMessage parseErrorInContext(
      JavaExpressionParseException ex,
      @CompilerMessageKey String messageKey,
      Object... contextArgs) {
    if (!ex.isFlowParseError()) {
      // Some other message key, whose format string this method does not know.
      return new DiagMessage(ex);
    }
    Object[] args = new Object[contextArgs.length + ex.args.length];
    System.arraycopy(contextArgs, 0, args, 0, contextArgs.length);
    System.arraycopy(ex.args, 0, args, contextArgs.length, ex.args.length);
    return new DiagMessage(Diagnostic.Kind.ERROR, messageKey, args);
  }

  /**
   * Returns a diagnostic message for a {@code @SideEffectsOnly} expression that cannot be parsed.
   * The message names the method whose annotation contains the expression, because the message
   * might be issued at a call site, which might be far from that method's declaration.
   *
   * @param ex the parse failure
   * @param declaringMethod the method on whose declaration the annotation appears
   * @param declExpr the expression as written in the annotation
   * @return a diagnostic message about the unparseable expression
   */
  public static DiagMessage sideEffectsOnlyParseError(
      JavaExpressionParseException ex, ExecutableElement declaringMethod, String declExpr) {
    return parseErrorInContext(
        ex,
        "flowexpr.parse.error.sideeffectsonly",
        declExpr,
        ElementUtils.getSimpleDescription(declaringMethod));
  }

  /**
   * Returns a diagnostic message for a contract expression that cannot be parsed. The message names
   * the contract annotation and the method that it appears on, because a method declaration can
   * carry several contract annotations.
   *
   * @param ex the parse failure
   * @param contract the contract whose expression cannot be parsed
   * @param methodTree the method declaration on which the contract annotation appears
   * @return a diagnostic message about the unparseable expression
   */
  private static DiagMessage contractParseError(
      JavaExpressionParseException ex, Contract contract, MethodTree methodTree) {
    return parseErrorInContext(
        ex,
        "flowexpr.parse.error.contract",
        contract.kind.errorKey,
        contract.expressionString,
        contract.contractAnnotation.getAnnotationType().asElement().getSimpleName(),
        ElementUtils.getSimpleDescription(TreeUtils.elementFromDeclaration(methodTree)));
  }

  /**
   * Issues an error for each expression of the method's {@code @SideEffectsOnly} annotation that
   * cannot be parsed in the scope of the method declaration.
   *
   * <p>A call to the method also issues the error, because the callee's declaration might not be
   * under compilation. This check issues the error where the programmer can fix it, and does so
   * even if the method is never called.
   *
   * @param tree a method declaration
   * @param methodElement the element for {@code tree}
   */
  protected void checkSideEffectsOnlyExpressions(MethodTree tree, ExecutableElement methodElement) {
    // This check is not conditional on "-AcheckPurityAnnotations", unlike the check of the method
    // body against the annotation.  Dataflow acts on a `@SideEffectsOnly` annotation whether or
    // not that option was supplied, so an annotation whose expressions cannot be parsed is an
    // error in every configuration.
    AnnotationMirror sideEffectsOnly =
        atypeFactory.getDeclAnnotation(methodElement, SideEffectsOnly.class);
    if (sideEffectsOnly == null) {
      // An inherited annotation is checked at the declaration that writes it.
      return;
    }
    for (String expression : atypeFactory.getSideEffectsOnlyExpressions(sideEffectsOnly)) {
      try {
        StringToJavaExpression.atMethodDecl(expression, methodElement, checker);
      } catch (JavaExpressionParseException ex) {
        // Every checker of a compound checker performs this check, so report the error only once.
        checker.reportOnce(
            getCurrentPath(), sideEffectsOnlyParseError(ex, methodElement, expression));
      }
    }
  }

  /**
   * Returns true if the given method is explicitly annotated with both @{@link SideEffectFree}
   * and @{@link Deterministic}. Those annotations can be replaced by @{@link Pure}.
   *
   * @param tree a method
   * @return true if a method is explicitly annotated with both @{@link SideEffectFree} and @{@link
   *     Deterministic}
   */
  private boolean isExplicitlySideEffectFreeAndDeterministic(MethodTree tree) {
    List<AnnotationMirror> annotationMirrors =
        TreeUtils.annotationsFromTypeAnnotationTrees(tree.getModifiers().getAnnotations());
    return AnnotationUtils.containsSame(annotationMirrors, SIDE_EFFECT_FREE)
        && AnnotationUtils.containsSame(annotationMirrors, DETERMINISTIC);
  }

  /**
   * Infers a purity annotation for {@code elt} by converting {@code purityKinds} into a method
   * annotation.
   *
   * <p>This method delegates to {@code WholeProgramInference.addMethodDeclarationAnnotation}, which
   * special-cases purity annotations: that method lubs a purity argument with whatever purity
   * annotation is already present on {@code elt}.
   *
   * @param purityKinds the set of purity kinds to use to infer the annotation
   * @param wpi the whole program inference instance to use to do the inferring
   * @param elt the element whose purity is being inferred
   */
  private void inferPurityAnno(
      EnumSet<PurityKind> purityKinds, WholeProgramInference wpi, ExecutableElement elt) {
    boolean sef = purityKinds.contains(PurityKind.SIDE_EFFECT_FREE);
    boolean det = purityKinds.contains(PurityKind.DETERMINISTIC);

    if (sef && det) {
      wpi.addMethodDeclarationAnnotation(elt, PURE, true);
    } else if (sef) {
      wpi.addMethodDeclarationAnnotation(elt, SIDE_EFFECT_FREE, true);
    } else if (det) {
      wpi.addMethodDeclarationAnnotation(elt, DETERMINISTIC, true);
    } else {
      wpi.addMethodDeclarationAnnotation(elt, IMPURE, true);
    }
  }

  /**
   * Issues a warning if the result type of the constructor declaration is not top. If it is a
   * supertype of the class, then a conflicting.annos error will also be issued by {@link
   * #isValidUse(AnnotatedTypeMirror.AnnotatedDeclaredType,AnnotatedTypeMirror.AnnotatedDeclaredType,Tree)}.
   *
   * @param constructorType the AnnotatedExecutableType for the constructor
   * @param constructorElement the element that declares the constructor
   */
  protected void checkConstructorResult(
      AnnotatedExecutableType constructorType, ExecutableElement constructorElement) {
    AnnotatedTypeMirror returnType = constructorType.getReturnType();
    AnnotationMirrorSet constructorAnnotations = returnType.getPrimaryAnnotations();
    AnnotationMirrorSet tops = qualHierarchy.getTopAnnotations();

    for (AnnotationMirror top : tops) {
      AnnotationMirror constructorAnno =
          qualHierarchy.findAnnotationInHierarchy(constructorAnnotations, top);
      if (!AnnotationUtils.areSame(top, constructorAnno)) {
        checker.reportWarning(
            constructorElement, "inconsistent.constructor.type", constructorAnno, top);
      }
    }
  }

  /** The purity property that a method was required to have, but does not have. */
  private enum PurityViolation {
    /** The method was required to be deterministic. */
    DETERMINISTIC("deterministic", "non-deterministic"),
    /** The method was required to be side-effect-free. */
    SIDE_EFFECT_FREE("side-effect-free", "side-effecting"),
    /** The method was required to be both deterministic and side-effect-free. */
    BOTH("deterministic side-effect-free", "non-deterministic side-effecting");

    /** How to describe the purity that the method was required to have. */
    private final String purityAdjective;

    /** How to describe a callee that does not have the required purity. */
    private final String calleeAdjective;

    /**
     * Creates a PurityViolation.
     *
     * @param purityAdjective how to describe the purity that the method was required to have
     * @param calleeAdjective how to describe a callee that does not have the required purity
     */
    PurityViolation(String purityAdjective, String calleeAdjective) {
      this.purityAdjective = purityAdjective;
      this.calleeAdjective = calleeAdjective;
    }
  }

  /**
   * If the invoked method or constructor has a purity annotation, checks each argument that is
   * passed to a functional-interface parameter: the code that the argument denotes must have the
   * purity that the callee requires of it, because the callee's body is permitted to call it.
   *
   * <p>How the argument is checked depends on its form. The body of a lambda is checked directly. A
   * method reference is checked against the declaration of the method it refers to. A lambda or
   * method reference whose functional method does not override the parameter's, because its type is
   * a functional subinterface that declares an unrelated functional method, is checked like any
   * other argument, since the subinterface's implementation of the parameter's functional method is
   * what runs. Each result expression of a conditional or switch expression is checked on its own,
   * because the type of such an expression is the parameter's type and says nothing about the code
   * that any result expression denotes. An effectively final functional-interface parameter of the
   * enclosing method needs no check, since the caller of that method already performed one. Any
   * other argument is checked against the functional method of its declared type. A cast of an
   * argument that denotes code is ignored; see {@link #withoutCastsOfCode}.
   *
   * <p>This check is skipped for a requirement that the parameter's own functional method already
   * makes, because {@link #checkLambdaPurity} and {@link
   * OverrideChecker#checkMethodReferencePurity} check that.
   *
   * <p>Only a parameter whose declared type is a functional interface is checked. No implementation
   * of {@code callee} can assume anything about an argument to any other parameter, such as one
   * whose type is a type variable or a varargs array; see {@link
   * PurityChecker#functionalParameterPurity}.
   *
   * @param callee the invoked method or constructor
   * @param args the arguments to {@code callee}
   */
  protected void checkFunctionalArguments(
      ExecutableElement callee, List<? extends ExpressionTree> args) {
    if (!checkPurityAnnotations || infer) {
      return;
    }
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    List<? extends VariableElement> params = callee.getParameters();
    // Computed only when a functional-interface parameter is found, because most callees have none.
    EnumSet<PurityKind> calleeKinds = null;
    // The expanded form of a varargs call passes any number of elements of its array.
    int numToCheck = Math.min(params.size(), args.size());
    for (int i = 0; i < numToCheck; i++) {
      ExecutableElement paramFunction = PurityChecker.parameterFunctionalMethod(callee, i, env);
      if (paramFunction == null) {
        continue;
      }
      if (calleeKinds == null) {
        calleeKinds = PurityChecker.functionalParameterKinds(atypeFactory, callee, env);
      }
      if (calleeKinds.isEmpty()) {
        return;
      }
      EnumSet<PurityKind> required = purityRequiredOfArgument(paramFunction, calleeKinds, true);
      if (required.isEmpty()) {
        continue;
      }
      checkFunctionalArgument(args.get(i), required, paramFunction, params.get(i), callee);
    }
  }

  /**
   * Returns the purity that a method whose purity is {@code methodKinds} requires of the argument
   * that is passed to a functional-interface parameter whose functional method is {@code
   * paramFunction}: the kinds that {@code paramFunction} does not already promise, less determinism
   * when the argument is a side-effect-free method that returns no value.
   *
   * @param paramFunction the functional method of a parameter's type
   * @param methodKinds the purity that a method requires of its functional-interface arguments
   * @param applyAssumptions true if the {@code -AassumeSideEffectFree} and {@code -AassumePure}
   *     command-line options should be applied
   * @return the purity required of the argument, which might be empty
   */
  private EnumSet<PurityKind> purityRequiredOfArgument(
      ExecutableElement paramFunction, EnumSet<PurityKind> methodKinds, boolean applyAssumptions) {
    EnumSet<PurityKind> paramKinds = PurityUtils.getPurityKinds(atypeFactory, paramFunction);
    EnumSet<PurityKind> required = EnumSet.copyOf(methodKinds);
    required.removeAll(paramKinds);
    if (PurityUtils.sideEffectFreeImpliesDeterministic(paramFunction.getReturnType())) {
      // Without a guarantee that the argument is side-effect-free, the argument must still be
      // checked for determinism, since its side effects can make a later call compute a different
      // value.
      if (paramKinds.contains(PurityKind.SIDE_EFFECT_FREE)
          || methodKinds.contains(PurityKind.SIDE_EFFECT_FREE)) {
        required.remove(PurityKind.DETERMINISTIC);
      } else if (applyAssumptions
          && assumeSideEffectFree
          && required.remove(PurityKind.DETERMINISTIC)) {
        // The assumption covers the methods that the argument calls, not the argument's own
        // code, so check that the argument is side-effect-free instead.
        required.add(PurityKind.SIDE_EFFECT_FREE);
      }
    }
    return required;
  }

  /**
   * Returns the purity kinds that whole-program inference can infer for {@code method}: the kinds
   * that annotations written on {@code method} guarantee, plus those of {@code kinds} that no call
   * to {@code method} would newly require of an argument that is passed to a functional-interface
   * parameter. See {@link #checkFunctionalArguments}.
   *
   * <p>Inference cannot annotate a lambda expression or a method reference, so it cannot make an
   * argument meet such a requirement; inferring the kind would introduce errors at call sites. A
   * requirement that calls to {@code method} already impose is not new: one that {@code method}
   * inherits from a method that it overrides, or that its {@code @SideEffectsOnly} annotation
   * imposes, counts as well as one that its written annotations impose. The written kinds are
   * always retained, so that inference neither weakens nor contradicts the written contract.
   *
   * <p>Discarding one kind can make another one required: determinism is required of an argument
   * that returns no value only when the argument is known to be side-effect-free. The computation
   * therefore repeats until what remains requires nothing new.
   *
   * @param method a method or constructor
   * @param kinds the purity kinds that might be inferred for {@code method}
   * @return the written kinds of {@code method}, plus the subset of {@code kinds} that calls to
   *     {@code method} would not newly require of arguments
   */
  private EnumSet<PurityKind> kindsSafeToInfer(
      ExecutableElement method, EnumSet<PurityKind> kinds) {
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    EnumSet<PurityKind> written = writtenPurityKinds(method);
    // A superset of `written`.
    EnumSet<PurityKind> alreadyRequired =
        PurityChecker.functionalParameterKinds(atypeFactory, method, env);
    EnumSet<PurityKind> result = EnumSet.copyOf(kinds);
    result.addAll(written);
    while (!result.equals(written)) {
      // Each kind in `newlyRequired` is in `result` but not in `written`, because a written kind
      // that is required of an argument is required already by `alreadyRequired`.
      EnumSet<PurityKind> newlyRequired = EnumSet.noneOf(PurityKind.class);
      for (int i = 0; i < method.getParameters().size(); i++) {
        ExecutableElement paramFunction = PurityChecker.parameterFunctionalMethod(method, i, env);
        if (paramFunction != null) {
          EnumSet<PurityKind> required = purityRequiredOfArgument(paramFunction, result, false);
          required.removeAll(purityRequiredOfArgument(paramFunction, alreadyRequired, false));
          newlyRequired.addAll(required);
        }
      }
      if (newlyRequired.isEmpty()) {
        break;
      }
      result.removeAll(newlyRequired);
    }
    return result;
  }

  /**
   * Returns the purity kinds that the purity annotations written on {@code method} -- in source
   * code or in an annotation file -- guarantee, ignoring those that {@code method} inherits.
   *
   * @param method a method or constructor
   * @return the purity kinds that the annotations written on {@code method} guarantee
   */
  private EnumSet<PurityKind> writtenPurityKinds(ExecutableElement method) {
    EnumSet<PurityKind> result = EnumSet.noneOf(PurityKind.class);
    AnnotationMirror pure = atypeFactory.getDeclAnnotation(method, Pure.class);
    if (pure != null && atypeFactory.isDeclAnnotationWrittenOn(method, pure)) {
      result.add(PurityKind.SIDE_EFFECT_FREE);
      result.add(PurityKind.DETERMINISTIC);
    }
    AnnotationMirror sideEffectFree = atypeFactory.getDeclAnnotation(method, SideEffectFree.class);
    if (sideEffectFree != null && atypeFactory.isDeclAnnotationWrittenOn(method, sideEffectFree)) {
      result.add(PurityKind.SIDE_EFFECT_FREE);
    }
    AnnotationMirror deterministic = atypeFactory.getDeclAnnotation(method, Deterministic.class);
    if (deterministic != null && atypeFactory.isDeclAnnotationWrittenOn(method, deterministic)) {
      result.add(PurityKind.DETERMINISTIC);
    }
    return result;
  }

  /**
   * Returns {@code expr} without parentheses, and also without casts if what they wrap denotes
   * code: a lambda, a method reference, a conditional expression, or a switch expression. A cast of
   * such an expression does not change the code that the expression denotes, so the operand is what
   * {@link #checkFunctionalArgument} checks.
   *
   * <p>A cast of any other expression is left in place, so that the argument is checked against the
   * functional method of the cast's type. That is the type of the value that the call receives,
   * just as for an argument that is not cast.
   *
   * @param expr an expression
   * @return {@code expr} without parentheses, and without casts of an expression that denotes code
   */
  private static ExpressionTree withoutCastsOfCode(ExpressionTree expr) {
    ExpressionTree withoutParens = TreeUtils.withoutParens(expr);
    ExpressionTree operand = TreeUtils.withoutParensOrCasts(withoutParens);
    return operand instanceof LambdaExpressionTree
            || operand instanceof MemberReferenceTree
            || operand instanceof ConditionalExpressionTree
            || operand instanceof SwitchExpressionTree
        ? operand
        : withoutParens;
  }

  /**
   * Checks that one argument to a functional-interface parameter has the given purity.
   *
   * @param arg the argument
   * @param required the purity that the argument's functional method must have
   * @param paramFunction the functional method of the parameter's type
   * @param param the parameter that {@code arg} is passed to
   * @param callee the invoked method or constructor
   */
  protected void checkFunctionalArgument(
      ExpressionTree arg,
      EnumSet<PurityKind> required,
      ExecutableElement paramFunction,
      VariableElement param,
      ExecutableElement callee) {
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    ExpressionTree argument = withoutCastsOfCode(arg);
    // A lambda or method reference whose type is a functional subinterface may implement an
    // abstract method that is unrelated to paramFunction; then the subinterface's implementation
    // of paramFunction is what runs, so the argument is checked against that implementation.
    boolean implementsParamFunction =
        !(argument instanceof LambdaExpressionTree || argument instanceof MemberReferenceTree)
            || implementsFunction(argument, paramFunction, env);

    if (implementsParamFunction && argument instanceof LambdaExpressionTree lambda) {
      TreePath body = atypeFactory.getPath(lambda.getBody());
      if (body == null) {
        // As in `checkLambdaPurity`, a body outside this compilation unit cannot be checked.
        return;
      }
      PurityResult r =
          PurityChecker.checkPurity(
              body,
              atypeFactory,
              TreePathUtil.enclosingMethod(getCurrentPath()),
              env,
              assumeSideEffectFree,
              assumeDeterministic,
              assumePureGetters);
      if (!r.isPure(required)) {
        // The errors in the body say what violates the requirement, and the error at the argument
        // says which callee and parameter impose it.
        reportPurityErrors(r, required);
        reportFunctionalArgumentError(arg, r.getKinds(), required, param, callee);
      }
      return;
    }

    if (argument instanceof ConditionalExpressionTree conditional) {
      checkFunctionalArgument(
          conditional.getTrueExpression(), required, paramFunction, param, callee);
      checkFunctionalArgument(
          conditional.getFalseExpression(), required, paramFunction, param, callee);
      return;
    }

    if (argument instanceof SwitchExpressionTree switchExpression) {
      SwitchExpressionScanner<Void, Void> scanner =
          new FunctionalSwitchExpressionScanner<>(
              (ExpressionTree resultExpression, Void unused) -> {
                checkFunctionalArgument(resultExpression, required, paramFunction, param, callee);
                return null;
              },
              (r1, r2) -> null);
      scanner.scanSwitchExpression(switchExpression, null);
      return;
    }

    EnumSet<PurityKind> argKinds;
    MethodTree enclosingMethod = TreePathUtil.enclosingMethod(getCurrentPath());
    if (implementsParamFunction && argument instanceof MemberReferenceTree memberReference) {
      argKinds = implementationPurityKinds(memberReference);
      // `f::apply`, where `f` is a functional-interface parameter of the enclosing method,
      // denotes the code that the caller of that method was required to check.
      argKinds.addAll(
          PurityChecker.functionalParameterCallPurity(
              atypeFactory,
              memberReference.getQualifierExpression(),
              TreeUtils.elementFromUse(memberReference),
              enclosingMethod,
              env));
    } else {
      ExecutableElement argFunction =
          functionalMethodOf(TreeUtils.typeOf(argument), paramFunction, env);
      if (argFunction == null) {
        // The argument is the null literal, or its type does not implement the parameter's
        // functional method (which javac has already reported).  There is nothing to check.
        return;
      }
      argKinds = implementationPurityKinds(argFunction);
      // If the argument is a functional-interface parameter of the enclosing method, the caller
      // of that method was required to check the code that argFunction runs.
      argKinds.addAll(
          PurityChecker.functionalParameterCallPurity(
              atypeFactory, argument, argFunction, enclosingMethod, env));
    }

    if (!argKinds.containsAll(required)) {
      reportFunctionalArgumentError(arg, argKinds, required, param, callee);
    }
  }

  /**
   * Reports that an argument to a functional-interface parameter lacks the purity that the callee
   * requires of it.
   *
   * @param arg the argument
   * @param argKinds the purity that the argument has
   * @param required the purity that the argument is required to have
   * @param param the parameter that {@code arg} is passed to
   * @param callee the invoked method or constructor
   */
  private void reportFunctionalArgumentError(
      ExpressionTree arg,
      EnumSet<PurityKind> argKinds,
      EnumSet<PurityKind> required,
      VariableElement param,
      ExecutableElement callee) {
    checker.reportErrorOnce(
        arg,
        "purity.functional.argument",
        param.getSimpleName(),
        ElementUtils.getSimpleDescription(callee),
        purityKindsToString(argKinds),
        purityKindsToString(required));
  }

  /**
   * Returns true if the functional method that {@code code} implements is {@code paramFunction} or
   * overrides it.
   *
   * @param code a lambda expression or method reference
   * @param paramFunction the functional method of a parameter's type
   * @param env the processing environment
   * @return true if {@code code} implements {@code paramFunction}
   */
  private static boolean implementsFunction(
      ExpressionTree code, ExecutableElement paramFunction, ProcessingEnvironment env) {
    TypeMirror functionalType = PurityChecker.functionalInterfaceType(TreeUtils.typeOf(code), env);
    return functionalType == null
        || PurityChecker.isSameOrOverrides(
            TypesUtils.findFunction(functionalType, env), paramFunction, env);
  }

  /**
   * Returns the method that {@code type} supplies for the functional method {@code paramFunction},
   * or null if it has none.
   *
   * <p>This is {@code paramFunction} itself when {@code type} is the functional interface, but an
   * argument can also be of a class type, including an anonymous class, that implements the
   * interface. The implementation is what will run, so its annotations are what matter. Likewise, a
   * functional subinterface can implement {@code paramFunction} with a default method and declare
   * an unrelated abstract method as its own functional method; the default method is what runs.
   *
   * @param type the type of an argument
   * @param paramFunction the functional method of the parameter's type
   * @param env the processing environment
   * @return the method of {@code type} that implements {@code paramFunction}, or null
   */
  private @Nullable ExecutableElement functionalMethodOf(
      TypeMirror type, ExecutableElement paramFunction, ProcessingEnvironment env) {
    Elements elements = env.getElementUtils();
    TypeMirror functionalType = PurityChecker.functionalInterfaceType(type, env);
    if (functionalType != null) {
      ExecutableElement function = TypesUtils.findFunction(functionalType, env);
      if (PurityChecker.isSameOrOverrides(function, paramFunction, env)) {
        return function;
      }
    }
    if (type.getKind() == TypeKind.TYPEVAR) {
      type = TypesUtils.upperBound(type);
    }
    if (type.getKind() != TypeKind.DECLARED && type.getKind() != TypeKind.INTERSECTION) {
      // Only a class or interface type declares methods.  The null type, which is the type of
      // the null literal, has an element whose members cannot be queried.
      return null;
    }
    TypeElement typeElement = TypesUtils.getTypeElement(type);
    if (typeElement == null) {
      return null;
    }
    // The members of a class that inherits its implementation from a superclass include both
    // that implementation and the interface's abstract method.  The implementation is what runs.
    ExecutableElement abstractMatch = null;
    for (ExecutableElement method : ElementFilter.methodsIn(elements.getAllMembers(typeElement))) {
      if (method.equals(paramFunction) || elements.overrides(method, paramFunction, typeElement)) {
        if (!method.getModifiers().contains(Modifier.ABSTRACT)) {
          return method;
        }
        if (abstractMatch == null) {
          abstractMatch = method;
        }
      }
    }
    return abstractMatch;
  }

  /**
   * Returns the purity of a method that implements a functional method: its declared purity, plus
   * whatever the command-line assumptions grant it, plus determinism if it is side-effect-free,
   * returns no value, and is not a constructor.
   *
   * @param method a method or constructor
   * @return the purity kinds of {@code method}
   */
  EnumSet<PurityKind> implementationPurityKinds(ExecutableElement method) {
    return addAssumedPurityKinds(PurityUtils.getPurityKinds(atypeFactory, method), method);
  }

  /**
   * Returns the purity of the method that {@code memberReference} refers to, as an implementation
   * of a functional method: its purity according to {@link #referencedMethodPurityKinds}, plus
   * whatever the command-line assumptions grant it, plus determinism if it is side-effect-free,
   * returns no value, and is not a constructor.
   *
   * @param memberReference a method reference
   * @return the purity kinds of the method that {@code memberReference} refers to
   */
  EnumSet<PurityKind> implementationPurityKinds(MemberReferenceTree memberReference) {
    return addAssumedPurityKinds(
        referencedMethodPurityKinds(memberReference), TreeUtils.elementFromUse(memberReference));
  }

  /**
   * Returns the purity of the method that {@code memberReference} refers to, according to the
   * method's purity annotations and without the command-line assumptions.
   *
   * <p>For an array constructor reference such as {@code String[]::new}, the referenced method is
   * synthetic and has no purity annotation. Creating an array modifies nothing that exists before
   * the call, so the result is {@link PurityKind#SIDE_EFFECT_FREE}. It is not deterministic, like
   * any object creation.
   *
   * @param memberReference a method reference
   * @return the purity kinds of the method that {@code memberReference} refers to
   */
  EnumSet<PurityKind> referencedMethodPurityKinds(MemberReferenceTree memberReference) {
    if (MemberReferenceKind.getMemberReferenceKind(memberReference)
        == MemberReferenceKind.ARRAY_CTOR) {
      return EnumSet.of(PurityKind.SIDE_EFFECT_FREE);
    }
    return PurityUtils.getPurityKinds(atypeFactory, TreeUtils.elementFromUse(memberReference));
  }

  /**
   * Adds to {@code purityKinds} whatever the command-line assumptions grant {@code method}, plus
   * determinism if {@code purityKinds} contains side-effect-freedom, {@code method} returns no
   * value, and {@code method} is not a constructor.
   *
   * @param purityKinds the purity kinds of {@code method}; this method side-effects it
   * @param method a method or constructor that implements a functional method
   * @return {@code purityKinds}
   */
  private EnumSet<PurityKind> addAssumedPurityKinds(
      EnumSet<PurityKind> purityKinds, ExecutableElement method) {
    // Like PurityChecker, apply each assumption to every method, including one with no purity
    // annotation, so that a method reference is treated exactly like a lambda whose body calls
    // the referenced method.
    if (assumeSideEffectFree) {
      purityKinds.add(PurityKind.SIDE_EFFECT_FREE);
    }
    if (assumeDeterministic) {
      purityKinds.add(PurityKind.DETERMINISTIC);
    }
    if (assumePureGetters && ElementUtils.isGetter(method)) {
      purityKinds.add(PurityKind.SIDE_EFFECT_FREE);
      purityKinds.add(PurityKind.DETERMINISTIC);
    }
    if (method.getKind() != ElementKind.CONSTRUCTOR) {
      // A constructor reference returns the new object, though the constructor's return type is
      // void.
      PurityUtils.addDeterminismOfVoidCall(purityKinds, method.getReturnType());
    }
    return purityKinds;
  }

  /**
   * Formats purity kinds for a diagnostic message, as the annotations that a user writes rather
   * than as the enum constant names that {@code EnumSet.toString} would produce.
   *
   * @param purityKinds a set of purity kinds
   * @return the annotations corresponding to {@code purityKinds}, space-separated
   */
  protected static String purityKindsToString(EnumSet<PurityKind> purityKinds) {
    if (purityKinds.isEmpty()) {
      return "(no side effect annotation)";
    }
    StringJoiner result = new StringJoiner(" ");
    for (PurityKind purityKind : purityKinds) {
      switch (purityKind) {
        case SIDE_EFFECT_FREE -> result.add("@SideEffectFree");
        case DETERMINISTIC -> result.add("@Deterministic");
      }
    }
    return result.toString();
  }

  /**
   * Reports errors found during purity checking.
   *
   * @param result the result of the purity analysis
   * @param expectedKinds the expected purity for the method
   */
  protected void reportPurityErrors(PurityResult result, EnumSet<PurityKind> expectedKinds) {
    assert !result.isPure(expectedKinds);
    EnumSet<PurityKind> violations = EnumSet.copyOf(expectedKinds);
    violations.removeAll(result.getKinds());
    if (violations.contains(PurityKind.DETERMINISTIC)
        || violations.contains(PurityKind.SIDE_EFFECT_FREE)) {
      PurityViolation violation;
      if (!violations.contains(PurityKind.SIDE_EFFECT_FREE)) {
        violation = PurityViolation.DETERMINISTIC;
      } else if (!violations.contains(PurityKind.DETERMINISTIC)) {
        violation = PurityViolation.SIDE_EFFECT_FREE;
      } else {
        violation = PurityViolation.BOTH;
      }
      for (ImpurityReason r : result.getNotBothReasons()) {
        reportPurityError(violation, r);
      }
      if (violations.contains(PurityKind.SIDE_EFFECT_FREE)) {
        for (ImpurityReason r : result.getNotSEFreeReasons()) {
          reportPurityError(PurityViolation.SIDE_EFFECT_FREE, r);
        }
      }
      if (violations.contains(PurityKind.DETERMINISTIC)) {
        for (ImpurityReason r : result.getNotDetReasons()) {
          reportPurityError(PurityViolation.DETERMINISTIC, r);
        }
      }
    }
  }

  /**
   * Reports a single purity error.
   *
   * @param violation the purity property that the method was required to have, but does not have
   * @param r the result to report
   */
  private void reportPurityError(PurityViolation violation, ImpurityReason r) {
    String reason = r.msgId();
    Tree tree = r.tree();
    @CompilerMessageKey String msgKey =
        switch (reason) {
          case "assign.array" -> "purity.assign.array";
          case "assign.field" -> "purity.assign.field";
          case "call" -> "purity.call";
          case "catch" -> "purity.catch";
          case "object.creation" -> "purity.object.creation";
          default -> customPurityMessageKey(reason);
        };
    Object[] args;
    if (reason.equals("call")) {
      ExecutableElement calleeElement;
      if (tree instanceof MethodInvocationTree mitree) {
        calleeElement = TreeUtils.elementFromUse(mitree);
      } else if (tree instanceof NewClassTree newClassTree) {
        calleeElement = TreeUtils.elementFromUse(newClassTree);
      } else {
        // `tree` is a resource of a try-with-resources statement, which implicitly calls `close()`.
        calleeElement =
            ElementUtils.resolveNoArgumentCall(
                TreeUtils.typeOf(tree), "close", atypeFactory.getProcessingEnv());
        if (calleeElement == null) {
          throw new BugInCF("No close() method for resource " + tree);
        }
      }
      args =
          new Object[] {
            violation.calleeAdjective,
            calleeElement.getEnclosingElement(),
            calleeElement.getSimpleName(),
            violation.purityAdjective
          };
    } else {
      args = new Object[] {violation.purityAdjective};
    }
    // The same tree can be checked more than once:  an initializer is checked as part of every
    // constructor that runs it.
    checker.reportErrorOnce(tree, msgKey, args);
  }

  /**
   * Returns the message key for a purity violation reason other than those that {@link
   * PurityChecker} produces. A checker that records its own reason, by calling {@code
   * PurityResult.addNotDetReason}, {@code addNotSEFreeReason}, or {@code addNotBothReason}, must
   * define the returned key in its own {@code messages.properties} file.
   *
   * @param reason the reason for the purity violation
   * @return the message key for the reason
   */
  @SuppressWarnings("compilermessages") // the key is defined by the checker that uses the reason
  private static @CompilerMessageKey String customPurityMessageKey(String reason) {
    return "purity." + reason;
  }

  /**
   * Checks the contracts written on a method declaration. Ensures that the postconditions hold on
   * exit, and that the contracts are well-formed.
   *
   * @param methodTree the method declaration
   * @param methodElement the method element
   * @param formalParamNames the formal parameter names
   * @param abstractMethod true if the method is abstract
   */
  private void checkContractsAtMethodDeclaration(
      MethodTree methodTree,
      ExecutableElement methodElement,
      List<String> formalParamNames,
      boolean abstractMethod) {
    Set<Contract> contracts = atypeFactory.getContractsFromMethod().getContracts(methodElement);

    if (contracts.isEmpty()) {
      return;
    }
    StringToJavaExpression stringToJavaExpr =
        stringExpr -> StringToJavaExpression.atMethodBody(stringExpr, methodTree, checker);
    for (Contract contract : contracts) {
      String expressionString = contract.expressionString;
      // This also reports errors in the annotation's dependent type expressions, for every
      // contract -- including preconditions and the contracts of abstract methods, whose
      // qualifiers are not checked below.
      AnnotationMirror annotation =
          contract.viewpointAdaptDependentTypeAnnotation(
              atypeFactory, stringToJavaExpr, methodTree);

      JavaExpression exprJe;
      try {
        exprJe = StringToJavaExpression.atMethodBody(expressionString, methodTree, checker);
      } catch (JavaExpressionParseException e) {
        checker.report(methodTree, contractParseError(e, contract, methodTree));
        continue;
      }
      if (!CFAbstractStore.canInsertJavaExpression(exprJe)) {
        checker.reportError(methodTree, "flowexpr.parse.error", expressionString);
        continue;
      }
      if (!abstractMethod && contract.kind != Contract.Kind.PRECONDITION) {
        // Check the contract, which is a postcondition.
        // Preconditions are checked at method invocations, not declarations.
        switch (contract.kind) {
          case POSTCONDITION -> checkPostcondition(methodTree, annotation, exprJe);
          case CONDITIONALPOSTCONDITION ->
              checkConditionalPostcondition(
                  methodTree,
                  annotation,
                  exprJe,
                  ((ConditionalPostcondition) contract).resultValue);
          default -> throw new BugInCF("Impossible: " + contract.kind);
        }
      }

      if (formalParamNames != null && formalParamNames.contains(expressionString)) {
        String locationOfExpression =
            contract.kind.errorKey
                + " "
                + contract.contractAnnotation.getAnnotationType().asElement().getSimpleName()
                + " on the declaration";
        checker.reportWarning(
            methodTree,
            "expression.parameter.name.shadows.field",
            locationOfExpression,
            methodTree.getName().toString(),
            expressionString,
            expressionString,
            formalParamNames.indexOf(expressionString) + 1);
      }

      checkParametersAreEffectivelyFinal(methodTree, exprJe);
    }
  }

  /**
   * Scans a {@link JavaExpression} and adds all the parameters in the {@code JavaExpression} to the
   * passed set.
   */
  private final JavaExpressionScanner<Set<Element>> findParameters =
      new JavaExpressionScanner<>() {
        @Override
        protected Void visitLocalVariable(LocalVariable localVarExpr, Set<Element> parameters) {
          if (localVarExpr.getElement().getKind() == ElementKind.PARAMETER) {
            parameters.add(localVarExpr.getElement());
          }
          return super.visitLocalVariable(localVarExpr, parameters);
        }
      };

  /**
   * Checks that the parameters used in {@code javaExpression} are effectively final for method
   * {@code methodDeclTree}.
   *
   * @param methodDeclTree a method declaration
   * @param javaExpression a Java expression
   */
  private void checkParametersAreEffectivelyFinal(
      MethodTree methodDeclTree, JavaExpression javaExpression) {
    // check that all parameters used in the expression are
    // effectively final, so that they cannot be modified
    Set<Element> parameters = new ArraySet<>(2);
    findParameters.scan(javaExpression, parameters);
    for (Element parameter : parameters) {
      if (!ElementUtils.isEffectivelyFinal(parameter)) {
        checker.reportError(
            methodDeclTree,
            "flowexpr.parameter.not.final",
            parameter.getSimpleName(),
            javaExpression);
      }
    }
  }

  /**
   * Checks that the expression's type is annotated with {@code annotation} at the regular exit
   * store.
   *
   * @param methodTree declaration of the method
   * @param annotation expression's type must have this annotation
   * @param expression the expression that must have an annotation
   */
  protected void checkPostcondition(
      MethodTree methodTree, AnnotationMirror annotation, JavaExpression expression) {
    @SuppressWarnings("nullness:assignment") // capture conversion of a @Nullable type variable
    CFAbstractStore<?, ?> exitStore = atypeFactory.getRegularExitStore(methodTree);
    if (exitStore == null) {
      // If there is no regular exitStore, then the method cannot reach the regular exit and
      // there is no need to check anything.
      return;
    }

    CFAbstractValue<?> value = exitStore.getValue(expression);
    AnnotationMirror inferredAnno = null;
    if (value != null) {
      AnnotationMirrorSet annos = value.getAnnotations();
      inferredAnno = qualHierarchy.findAnnotationInSameHierarchy(annos, annotation);
    }
    if (!checkContract(expression, annotation, inferredAnno, exitStore)) {
      String expressionString = expression.toString();
      checker.reportError(
          methodTree,
          "contracts.postcondition",
          methodTree.getName(),
          contractExpressionAndType(expressionString, inferredAnno),
          contractExpressionAndType(expressionString, annotation));
    }
  }

  /**
   * Returns a string representation of an expression and type qualifier.
   *
   * @param expression a Java expression
   * @param qualifier the expression's type, or null if no information is available
   * @return a string representation of the expression and type qualifier
   */
  protected String contractExpressionAndType(
      String expression, @Nullable AnnotationMirror qualifier) {
    if (qualifier == null) {
      return "no information about " + expression;
    } else {
      return expression
          + " is "
          + atypeFactory.getAnnotationFormatter().formatAnnotationMirror(qualifier);
    }
  }

  /**
   * Checks that the expression's type is annotated with {@code annotation} at every regular exit
   * that returns {@code result}.
   *
   * @param methodTree tree of method with the postcondition
   * @param annotation expression's type must have this annotation
   * @param expression the expression that the postcondition concerns
   * @param result result for which the postcondition is valid
   */
  protected void checkConditionalPostcondition(
      MethodTree methodTree,
      AnnotationMirror annotation,
      JavaExpression expression,
      boolean result) {
    TypeMirror returnType = TreeUtils.typeOf(methodTree.getReturnType());
    if (!TypesUtils.isBooleanType(returnType)) {
      checker.reportError(methodTree, "contracts.conditional.postcondition.returntype");
      // The annotation is invalid. No reason to check further.
      return;
    }

    for (ReturnStatementStore<?, ?> pair : atypeFactory.getReturnStatementStores(methodTree)) {
      ReturnNode returnStmt = pair.returnNode();

      Node retValNode = returnStmt.getResult();

      TransferResult<?, ?> transferResult = pair.transferResult();
      if (transferResult == null) {
        // Unreachable return statements have no stores, but there is no need to check them.
        continue;
      }
      CFAbstractStore<?, ?> exitStore =
          (CFAbstractStore<?, ?>)
              (result ? transferResult.getThenStore() : transferResult.getElseStore());
      @SuppressWarnings("nullness:assignment") // capture conversion of a @Nullable type variable
      CFAbstractValue<?> value = exitStore.getValue(expression);

      // Don't check if the returned value certainly does not match `result`, as for a boolean
      // literal or `(b ^ true) & false`.  For such an impossible outcome, the store is an arbitrary
      // placeholder.
      if (retValNode != null && !NodeUtils.canEvaluateTo(retValNode, result)) {
        continue;
      }
      AnnotationMirror inferredAnno = null;
      if (value != null) {
        AnnotationMirrorSet annos = value.getAnnotations();
        inferredAnno = qualHierarchy.findAnnotationInSameHierarchy(annos, annotation);
      }

      if (!checkContract(expression, annotation, inferredAnno, exitStore)) {
        checker.reportError(
            returnStmt.getTree(),
            "contracts.conditional.postcondition",
            methodTree.getName(),
            result,
            contractExpressionAndType(expression.toString(), inferredAnno),
            contractExpressionAndType(expression.toString(), annotation));
      }
    }
  }

  @Override
  public Void visitTypeParameter(TypeParameterTree tree, Void p) {
    if (tree.getBounds().size() > 1) {
      // The upper bound of the type parameter is an intersection
      AnnotatedTypeVariable type =
          (AnnotatedTypeVariable) atypeFactory.getAnnotatedTypeFromTypeTree(tree);
      AnnotatedIntersectionType intersection = (AnnotatedIntersectionType) type.getUpperBound();
      checkExplicitAnnotationsOnIntersectionBounds(intersection, tree.getBounds());
    }
    validateTypeOf(tree);

    return super.visitTypeParameter(tree, p);
  }

  /**
   * Issues an "explicit.annotation.ignored" warning if any explicit annotation on an intersection
   * bound is not the same as the primary annotation of the given intersection type.
   *
   * @param intersection type to use
   * @param boundTrees trees of {@code intersection} bounds
   */
  protected void checkExplicitAnnotationsOnIntersectionBounds(
      AnnotatedIntersectionType intersection, List<? extends Tree> boundTrees) {
    for (Tree boundTree : boundTrees) {
      if (!(boundTree instanceof AnnotatedTypeTree att)) {
        continue;
      }
      List<? extends AnnotationMirror> explicitAnnos = TreeUtils.annotationsFromTree(att);
      for (AnnotationMirror explicitAnno : explicitAnnos) {
        if (atypeFactory.isSupportedQualifier(explicitAnno)) {
          AnnotationMirror anno = intersection.getPrimaryAnnotationInHierarchy(explicitAnno);
          if (!AnnotationUtils.areSame(anno, explicitAnno)) {
            checker.reportWarning(
                boundTree, "explicit.annotation.ignored", explicitAnno, anno, explicitAnno, anno);
          }
        }
      }
    }
  }

  // **********************************************************************
  // Assignment checkers and pseudo-assignments
  // **********************************************************************

  @Override
  public Void visitVariable(VariableTree tree, Void p) {

    // boilerplate
    long startMillis = System.currentTimeMillis();
    Tree startSlowTypeCheckingTree = slowTypecheckingTree;

    warnAboutTypeAnnotationsTooEarly(tree, tree.getModifiers());

    // VariableTree#getType returns null for binding variables from a DeconstructionPatternTree.
    if (tree.getType() != null) {
      visitAnnotatedType(tree.getModifiers().getAnnotations(), tree.getType());
    }

    AnnotatedTypeMirror variableType = atypeFactory.getAnnotatedTypeLhs(tree);

    atypeFactory.getDependentTypesHelper().checkTypeForErrorExpressions(variableType, tree);
    Element varElt = TreeUtils.elementFromDeclaration(tree);
    if (varElt.getKind() == ElementKind.ENUM_CONSTANT) {
      commonAssignmentCheck(tree, tree.getInitializer(), "enum.declaration");
    } else
    // If there's no assignment in this variable declaration, skip it.
    if (tree.getInitializer() != null) {
      commonAssignmentCheck(tree, tree.getInitializer(), "assignment");
    } else {
      // commonAssignmentCheck validates the type of `tree`,
      // so only validate if commonAssignmentCheck wasn't called.
      validateTypeOf(tree);
    }
    if (!TreeUtils.isVariableTypeInferred(getCurrentPath())) {
      warnRedundantAnnotations(tree, variableType);
    }
    Void result = super.visitVariable(tree, p);

    checkSlowTypechecking(tree, startSlowTypeCheckingTree, startMillis);

    return result;
  }

  /**
   * Issues a "redundant.anno" warning if the annotation written on the type is the same as the
   * default annotation for this type and location.
   *
   * @param tree an AST node
   * @param type get the explicit annotation on this type and compare it with the default one for
   *     this type and location
   */
  protected void warnRedundantAnnotations(Tree tree, AnnotatedTypeMirror type) {
    if (!warnRedundantAnnotations) {
      return;
    }
    Set<AnnotationMirror> explicitAnnos = type.getExplicitAnnotations();
    if (explicitAnnos.isEmpty()) {
      return;
    }
    if (tree == null) {
      throw new BugInCF("unexpected null tree argument!");
    }

    AnnotatedTypeMirror defaultAtm = atypeFactory.getDefaultAnnotationsForWarnRedundant(tree, type);
    for (AnnotationMirror explicitAnno : explicitAnnos) {
      AnnotationMirror defaultAm = defaultAtm.getPrimaryAnnotationInHierarchy(explicitAnno);
      if (defaultAm != null && AnnotationUtils.areSame(defaultAm, explicitAnno)) {
        checker.reportWarning(tree, "redundant.anno", defaultAtm);
      }
    }
  }

  /**
   * Warns if a type annotation is written before a modifier such as "public" or before a
   * declaration annotation.
   *
   * @param tree a VariableTree or a MethodTree
   * @param modifiersTree the modifiers sub-tree of tree
   */
  private void warnAboutTypeAnnotationsTooEarly(Tree tree, ModifiersTree modifiersTree) {

    // Don't issue warnings about compiler-inserted modifiers.
    // This simple code completely igonores enum constants and try-with-resources declarations.
    // It could be made to catch some user errors in those locations, but it doesn't seem worth
    // the effort to do so.
    if (tree instanceof VariableTree vt) {
      ElementKind varKind = TreeUtils.elementFromDeclaration(vt).getKind();
      switch (varKind) {
        case ENUM_CONSTANT -> {
          // Enum constants are "public static final" by default, so the annotation always
          // appears to be before "public".
          return;
        }
        case RESOURCE_VARIABLE -> {
          // Try-with-resources variables are "final" by default, so the annotation always
          // appears to be before "final".
          return;
        }
        default -> {
          if (TreeUtils.isAutoGeneratedRecordMember(tree)) {
            // Annotations can appear on record fields before the class body, so don't
            // issue a warning about those.
            return;
          }
          // Nothing to do
        }
      }
    }

    Set<Modifier> modifierSet = modifiersTree.getFlags();
    List<? extends AnnotationTree> annotations = modifiersTree.getAnnotations();

    if (annotations.isEmpty()) {
      return;
    }

    // Warn about type annotations written before modifiers such as "public".  javac retains no
    // information about modifier locations.  So, this is a very partial check:  Issue a warning
    // if a type annotation is at the very beginning of the VariableTree, and a modifier follows
    // it.

    // Check if a type annotation precedes a declaration annotation.
    int lastDeclAnnoIndex = -1;
    for (int i = annotations.size() - 1; i > 0; i--) { // no need to check index 0
      if (!isTypeAnnotation(annotations.get(i))) {
        lastDeclAnnoIndex = i;
        break;
      }
    }
    if (lastDeclAnnoIndex != -1) {
      // Usually, there are few bad invariant annotations.
      List<AnnotationTree> badTypeAnnos = new ArrayList<>(2);
      for (int i = 0; i < lastDeclAnnoIndex; i++) {
        AnnotationTree anno = annotations.get(i);
        if (isTypeAnnotation(anno)) {
          badTypeAnnos.add(anno);
        }
      }
      if (!badTypeAnnos.isEmpty()) {
        checker.reportWarning(
            tree, "type.anno.before.decl.anno", badTypeAnnos, annotations.get(lastDeclAnnoIndex));
      }
    }

    // Determine the length of the text that ought to precede the first type annotation.
    // If the type annotation appears before that text could appear, then warn that a
    // modifier appears after the type annotation.
    // TODO: in the future, account for the lengths of declaration annotations.  Length of
    // toString of the annotation isn't useful, as it might be different length than original
    // input.  Can use JCTree.getEndPosition(EndPosTable) and
    // com.sun.tools.javac.tree.EndPosTable, but it requires -Xjcov.
    AnnotationTree firstAnno = annotations.get(0);
    if (!modifierSet.isEmpty() && isTypeAnnotation(firstAnno)) {
      int precedingTextLength = 0;
      for (Modifier m : modifierSet) {
        precedingTextLength += m.toString().length() + 1; // +1 for the space
      }
      int annoStartPos = ((JCTree) firstAnno).getStartPosition();
      int varStartPos = ((JCTree) tree).getStartPosition();
      if (annoStartPos < varStartPos + precedingTextLength) {
        checker.reportWarning(tree, "type.anno.before.modifier", firstAnno, modifierSet);
      }
    }
  }

  /**
   * Returns true if the given annotation is a type annotation: that is, its definition is
   * meta-annotated with {@code @Target({TYPE_USE,....})}.
   */
  private boolean isTypeAnnotation(AnnotationTree anno) {
    Tree annoType = anno.getAnnotationType();
    ClassSymbol annoSymbol =
        switch (annoType.getKind()) {
          case IDENTIFIER -> (ClassSymbol) ((JCIdent) annoType).sym;
          case MEMBER_SELECT -> (ClassSymbol) ((JCFieldAccess) annoType).sym;
          default -> throw new BugInCF("Unhandled kind: " + annoType.getKind() + " for " + anno);
        };
    for (AnnotationMirror metaAnno : annoSymbol.getAnnotationMirrors()) {
      if (AnnotationUtils.areSameByName(metaAnno, TARGET)) {
        AnnotationValue av = metaAnno.getElementValues().get(targetValueElement);
        return AnnotationUtils.annotationValueContainsToString(av, "TYPE_USE");
      }
    }

    return false;
  }

  /**
   * Performs two checks: subtyping and assignability checks, using {@link
   * #commonAssignmentCheck(Tree, ExpressionTree, String, Object[])}.
   *
   * <p>If the subtype check fails, it issues an "assignment" error.
   */
  @Override
  public Void visitAssignment(AssignmentTree tree, Void p) {
    commonAssignmentCheck(tree.getVariable(), tree.getExpression(), "assignment");
    return super.visitAssignment(tree, p);
  }

  /**
   * Performs a subtype check, to test whether the tree expression iterable type is a subtype of the
   * variable type in the enhanced for loop.
   *
   * <p>If the subtype check fails, it issues an "enhancedfor" error.
   */
  @Override
  public Void visitEnhancedForLoop(EnhancedForLoopTree tree, Void p) {

    // boilerplate
    long startMillis = System.currentTimeMillis();
    Tree startSlowTypeCheckingTree = slowTypecheckingTree;

    AnnotatedTypeMirror var = atypeFactory.getAnnotatedTypeLhs(tree.getVariable());
    AnnotatedTypeMirror iteratedType = atypeFactory.getIterableElementType(tree.getExpression());
    boolean valid = validateTypeOf(tree.getVariable());
    if (valid) {
      commonAssignmentCheck(var, iteratedType, tree.getExpression(), "enhancedfor");
    }
    Void result = super.visitEnhancedForLoop(tree, p);

    checkSlowTypechecking(tree, startSlowTypeCheckingTree, startMillis);

    return result;
  }

  /**
   * Performs a method invocation check.
   *
   * <p>An invocation of a method, m, on the receiver, r, is valid only if:
   *
   * <ul>
   *   <li>passed arguments are subtypes of corresponding m parameters
   *   <li>r is a subtype of m receiver type
   *   <li>if m is generic, passed type arguments are subtypes of m type variables
   * </ul>
   */
  @Override
  public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {

    // boilerplate
    long startMillis = System.currentTimeMillis();
    Tree startSlowTypeCheckingTree = slowTypecheckingTree;

    // Skip calls to the Enum constructor (they're generated by javac and
    // hard to check), also see CFGBuilder.visitMethodInvocation.
    if (TreeUtils.elementFromUse(tree) == null || TreeUtils.isEnumSuperCall(tree)) {
      return super.visitMethodInvocation(tree, p);
    }

    if (shouldSkipUses(tree)) {
      return super.visitMethodInvocation(tree, p);
    }
    ParameterizedExecutableType preInference =
        atypeFactory.methodFromUseWithoutTypeArgInference(tree);
    if (!preInference.executableType().getElement().getTypeParameters().isEmpty()
        && preInference.typeArgs().isEmpty()) {
      if (!checkTypeArgumentInference(tree, preInference.executableType())) {
        return null;
      }
    }
    ParameterizedExecutableType mType = atypeFactory.methodFromUse(tree);
    AnnotatedExecutableType invokedMethod = mType.executableType();
    List<AnnotatedTypeMirror> typeargs = mType.typeArgs();

    List<AnnotatedTypeParameterBounds> paramBounds =
        CollectionsP.mapList(AnnotatedTypeVariable::getBounds, invokedMethod.getTypeVariables());

    ExecutableElement method = invokedMethod.getElement();
    CharSequence methodName = ElementUtils.getSimpleDescription(method);
    checkTypeArguments(
        tree,
        paramBounds,
        typeargs,
        tree.getTypeArguments(),
        methodName,
        invokedMethod.getTypeVariables());
    List<AnnotatedTypeMirror> params =
        AnnotatedTypes.adaptParameters(atypeFactory, invokedMethod, tree.getArguments(), tree);
    checkArguments(params, tree.getArguments(), methodName, method.getParameters());
    checkVarargs(invokedMethod, tree);
    checkFunctionalArguments(method, tree.getArguments());

    if (ElementUtils.isMethod(
        invokedMethod.getElement(), vectorCopyInto, atypeFactory.getProcessingEnv())) {
      typeCheckVectorCopyIntoArgument(tree, params);
    }

    ExecutableElement invokedMethodElement = invokedMethod.getElement();
    if (!ElementUtils.isStatic(invokedMethodElement) && !TreeUtils.isSuperConstructorCall(tree)) {
      checkMethodInvocability(invokedMethod, tree);
    }

    // check precondition annotations
    checkPreconditions(
        tree, atypeFactory.getContractsFromMethod().getPreconditions(invokedMethodElement));

    if (TreeUtils.isSuperConstructorCall(tree)) {
      checkSuperConstructorCall(tree);
    } else if (TreeUtils.isThisConstructorCall(tree)) {
      checkThisConstructorCall(tree);
    }

    // Do not call super, as that would observe the arguments without
    // a set assignment context.
    scan(tree.getMethodSelect(), p);

    checkSlowTypechecking(tree, startSlowTypeCheckingTree, startMillis);

    return null; // super.visitMethodInvocation(tree, p);
  }

  /**
   * Reports a "type.arguments.not.inferred" error if type argument inference fails and returns
   * false if inference fails.
   *
   * @param tree a tree that requires type argument inference
   * @param methodType the type of the method before type argument substitution
   * @return true if type argument inference succeeds
   */
  private boolean checkTypeArgumentInference(
      ExpressionTree tree, AnnotatedExecutableType methodType) {
    InferenceResult args =
        atypeFactory.getTypeArgumentInference().inferTypeArgs(atypeFactory, tree, methodType);
    if (args != null && !args.inferenceFailed()) {
      return true;
    }
    if (args.inferenceCrashed()) {
      checker.reportError(
          tree,
          "type.argument.inference.crashed",
          ElementUtils.getSimpleDescription(methodType.getElement()),
          args == null ? "" : args.getErrorMsg());
      return false;
    }
    checker.reportError(
        tree,
        "type.arguments.not.inferred",
        ElementUtils.getSimpleDescription(methodType.getElement()),
        args == null ? "" : args.getErrorMsg());
    return false;
  }

  /**
   * Checks that the following rule is satisfied: The type on a constructor declaration must be a
   * supertype of the return type of the "this()" invocation within that constructor.
   *
   * <p>Subclasses can override this method to change the behavior for just "this" constructor
   * class. Or override {@link #checkThisOrSuperConstructorCall(MethodInvocationTree, String)} to
   * change the behavior for "this" and "super" constructor calls.
   *
   * @param thisCall the AST node for the constructor call
   */
  protected void checkThisConstructorCall(MethodInvocationTree thisCall) {
    checkThisOrSuperConstructorCall(thisCall, "this.invocation");
  }

  /**
   * Checks that the following rule is satisfied: The type on a constructor declaration must be a
   * supertype of the return type of the "super()" invocation within that constructor.
   *
   * <p>Subclasses can override this method to change the behavior for just "super" constructor
   * class. Or override {@link #checkThisOrSuperConstructorCall(MethodInvocationTree, String)} to
   * change the behavior for "this" and "super" constructor calls.
   *
   * @param superCall the AST node for the super constructor call
   */
  protected void checkSuperConstructorCall(MethodInvocationTree superCall) {
    checkThisOrSuperConstructorCall(superCall, "super.invocation");
  }

  /**
   * Checks that the following rule is satisfied: The type on a constructor declaration must be a
   * supertype of the return type of the "this()" or "super()" invocation within that constructor.
   *
   * @param call the AST node for the constructor call
   * @param errorKey the error message key to use if the check fails
   */
  protected void checkThisOrSuperConstructorCall(
      MethodInvocationTree call, @CompilerMessageKey String errorKey) {
    TreePath path = atypeFactory.getPath(call);
    MethodTree enclosingMethod = TreePathUtil.enclosingMethod(path);
    AnnotatedTypeMirror superType = atypeFactory.getAnnotatedType(call);
    AnnotatedExecutableType constructorType = atypeFactory.getAnnotatedType(enclosingMethod);
    AnnotatedTypeMirror returnType = constructorType.getReturnType();
    AnnotationMirrorSet topAnnotations = qualHierarchy.getTopAnnotations();
    for (AnnotationMirror topAnno : topAnnotations) {
      if (!typeHierarchy.isSubtypeShallowEffective(superType, returnType, topAnno)) {
        AnnotationMirror superAnno = superType.getPrimaryAnnotationInHierarchy(topAnno);
        AnnotationMirror constructorReturnAnno =
            returnType.getPrimaryAnnotationInHierarchy(topAnno);
        checker.reportError(call, errorKey, constructorReturnAnno, call, superAnno);
      }
    }
  }

  /**
   * If the given invocation is a varargs invocation, checks that the array type of actual varargs
   * is a subtype of the corresponding formal parameter; issues an "argument" error if not.
   *
   * <p>The caller must type-check for each element in varargs before or after calling this method.
   *
   * @see #checkArguments
   * @param invokedMethod the method type to be invoked
   * @param tree method or constructor invocation tree
   */
  protected void checkVarargs(AnnotatedExecutableType invokedMethod, Tree tree) {
    if (!TreeUtils.isVarargsCall(tree)) {
      // If not a varargs invocation, type checking is already done in checkArguments.
      return;
    }

    List<AnnotatedTypeMirror> formals = invokedMethod.getParameterTypes();
    int numFormals = formals.size();
    int lastArgIndex = numFormals - 1;
    // This is the varags type, an array.
    AnnotatedArrayType lastParamAnnotatedType = (AnnotatedArrayType) formals.get(lastArgIndex);

    AnnotatedTypeMirror wrappedVarargsType = atypeFactory.getAnnotatedTypeVarargsArray(tree);

    // When dataflow analysis is not enabled, it will be null and we can suppose there is no
    // annotation to be checked for generated varargs array.
    if (wrappedVarargsType == null) {
      return;
    }

    // The component type of wrappedVarargsType might not be a subtype of the component type of
    // lastParamAnnotatedType due to the difference of type inference between for an expression
    // and an invoked method element. We can consider that the component type of actual is same
    // with formal one because type checking for elements will be done in checkArguments. This
    // is also needed to avoid duplicating error message caused by elements in varargs.
    if (wrappedVarargsType.getKind() == TypeKind.ARRAY) {
      ((AnnotatedArrayType) wrappedVarargsType)
          .setComponentType(lastParamAnnotatedType.getComponentType());
    }

    commonAssignmentCheck(lastParamAnnotatedType, wrappedVarargsType, tree, "varargs");
  }

  /**
   * Checks that all the given {@code preconditions} hold true immediately prior to the method
   * invocation or variable access at {@code tree}.
   *
   * @param tree the method invocation; immediately prior to it, the preconditions must hold true
   * @param preconditions the preconditions to be checked
   */
  protected void checkPreconditions(MethodInvocationTree tree, Set<Precondition> preconditions) {
    // This check is needed for the GUI effects and Units Checkers tests to pass.
    // TODO: Remove this check and investigate the root cause.
    if (preconditions.isEmpty()) {
      return;
    }

    StringToJavaExpression stringToJavaExpr =
        stringExpr -> StringToJavaExpression.atMethodInvocation(stringExpr, tree, checker);
    for (Contract c : preconditions) {
      Precondition p = (Precondition) c;
      String expressionString = p.expressionString;
      AnnotationMirror anno =
          c.viewpointAdaptDependentTypeAnnotation(atypeFactory, stringToJavaExpr, tree);
      JavaExpression exprJe;
      try {
        exprJe = StringToJavaExpression.atMethodInvocation(expressionString, tree, checker);
      } catch (JavaExpressionParseException e) {
        // report errors here
        checker.report(tree, new DiagMessage(e));
        return;
      }

      @SuppressWarnings("nullness:assignment") // capture conversion of a @Nullable type variable
      CFAbstractStore<?, ?> store = atypeFactory.getStoreBefore(tree);
      CFAbstractValue<?> value = null;
      if (CFAbstractStore.canInsertJavaExpression(exprJe)) {
        value = store.getValue(exprJe);
      }
      AnnotationMirror inferredAnno = null;
      if (value != null) {
        AnnotationMirrorSet annos = value.getAnnotations();
        inferredAnno = qualHierarchy.findAnnotationInSameHierarchy(annos, anno);
      } else {
        // If the expression is "this", then get the type of the method receiver.
        // TODO: There are other expressions that can be converted to trees, "#1" for
        // example.
        if (expressionString.equals("this")) {
          AnnotatedTypeMirror atype = atypeFactory.getReceiverType(tree);
          if (atype != null) {
            AnnotationMirrorSet annos = atype.getAnnotations();
            inferredAnno = qualHierarchy.findAnnotationInSameHierarchy(annos, anno);
          }
        }

        if (inferredAnno == null) {
          // If there is no information in the store (possible if e.g., no refinement
          // of the field has occurred), use top instead of automatically
          // issuing a warning. This is not perfectly precise: for example,
          // if jeExpr is a field it would be more precise to use the field's
          // declared type rather than top. However, doing so would be unsound
          // in at least three circumstances where the type of the field depends
          // on the type of the receiver: (1) all fields in Nullness Checker,
          // because of possibility that the receiver is under initialization,
          // (2) polymorphic fields, and (3) fields whose type is a type variable.
          // Using top here instead means that there is no need for special cases
          // for these situations.
          inferredAnno = qualHierarchy.getTopAnnotation(anno);
        }
      }
      if (!checkContract(exprJe, anno, inferredAnno, store)) {
        if (exprJe != null) {
          expressionString = exprJe.toString();
        }
        checker.reportError(
            tree,
            "contracts.precondition",
            tree.getMethodSelect().toString(),
            contractExpressionAndType(expressionString, inferredAnno),
            contractExpressionAndType(expressionString, anno));
      }
    }
  }

  /**
   * Returns true if and only if {@code inferredAnnotation} is valid for a given expression to match
   * the {@code necessaryAnnotation}.
   *
   * <p>By default, {@code inferredAnnotation} must be a subtype of (or equal to) {@code
   * necessaryAnnotation}, but subclasses might override this behavior.
   *
   * @param expr an expression
   * @param necessaryAnnotation the annotation that is required for the expression
   * @param inferredAnnotation the annotation that is inferred for the expression
   * @param store the store
   * @return true if {@code inferredAnnotation} is a subtype of {@code necessaryAnnotation}
   */
  protected boolean checkContract(
      JavaExpression expr,
      AnnotationMirror necessaryAnnotation,
      AnnotationMirror inferredAnnotation,
      CFAbstractStore<?, ?> store) {
    if (inferredAnnotation == null) {
      return false;
    }
    TypeMirror exprTM = expr.getType();
    return qualHierarchy.isSubtypeShallow(inferredAnnotation, necessaryAnnotation, exprTM);
  }

  /**
   * Type-checks the method arguments of {@code Vector.copyInto()}.
   *
   * <p>The Checker Framework special-cases the method invocation, as its type safety cannot be
   * expressed by Java's type system.
   *
   * <p>For a Vector {@code v} of type {@code Vector<E>}, the method invocation {@code
   * v.copyInto(arr)} is type-safe iff {@code arr} is an array of type {@code T[]}, where {@code T}
   * is a subtype of {@code E}.
   *
   * <p>In other words, this method checks that the type argument of the receiver method is a
   * subtype of the component type of the passed array argument.
   *
   * @param tree a method invocation of {@code Vector.copyInto()}
   * @param params the types of the parameters of {@code Vector.copyInto()}
   */
  protected void typeCheckVectorCopyIntoArgument(
      MethodInvocationTree tree, List<? extends AnnotatedTypeMirror> params) {
    assert params.size() == 1
        : "invalid no. of parameters " + params + " found for method invocation " + tree;
    assert tree.getArguments().size() == 1
        : "invalid no. of arguments in method invocation " + tree;

    AnnotatedTypeMirror passed = atypeFactory.getAnnotatedType(tree.getArguments().get(0));
    AnnotatedArrayType passedAsArray = (AnnotatedArrayType) passed;

    AnnotatedTypeMirror receiver = atypeFactory.getReceiverType(tree);
    AnnotatedDeclaredType receiverAsVector =
        AnnotatedTypes.asSuper(atypeFactory, receiver, vectorType);
    if (receiverAsVector.getTypeArguments().isEmpty()) {
      return;
    }

    AnnotatedTypeMirror argComponent = passedAsArray.getComponentType();
    AnnotatedTypeMirror vectorTypeArg = receiverAsVector.getTypeArguments().get(0);
    Tree errorLocation = tree.getArguments().get(0);
    if (TypesUtils.isErasedSubtype(
        vectorTypeArg.getUnderlyingType(), argComponent.getUnderlyingType(), types)) {
      commonAssignmentCheck(argComponent, vectorTypeArg, errorLocation, "vector.copyinto");
    } else {
      checker.reportError(errorLocation, "vector.copyinto", vectorTypeArg, argComponent);
    }
  }

  /**
   * Performs a new class invocation check.
   *
   * <p>An invocation of a constructor, c, is valid only if:
   *
   * <ul>
   *   <li>passed arguments are subtypes of corresponding c parameters
   *   <li>if c is generic, passed type arguments are subtypes of c type variables
   * </ul>
   */
  @Override
  public Void visitNewClass(NewClassTree tree, Void p) {
    if (checker.shouldSkipUses(TreeUtils.elementFromUse(tree))) {
      return super.visitNewClass(tree, p);
    }

    ParameterizedExecutableType preInference =
        atypeFactory.constructorFromUseWithoutTypeArgInference(tree);
    if (!preInference.executableType().getElement().getTypeParameters().isEmpty()
        || TreeUtils.isDiamondTree(tree)) {
      if (!checkTypeArgumentInference(tree, preInference.executableType())) {
        return null;
      }
    }

    ParameterizedExecutableType fromUse = atypeFactory.constructorFromUse(tree);
    AnnotatedExecutableType constructorType = fromUse.executableType();
    List<AnnotatedTypeMirror> typeargs = fromUse.typeArgs();

    List<? extends ExpressionTree> passedArguments = tree.getArguments();
    List<AnnotatedTypeMirror> params =
        AnnotatedTypes.adaptParameters(atypeFactory, constructorType, passedArguments, tree);

    // For an anonymous class, the super constructor is the one that the anonymous constructor
    // calls, and its parameters correspond to the arguments of `tree`.
    ExecutableElement superConstructor = TreeUtils.getSuperConstructor(tree);
    CharSequence constructorName = ElementUtils.getSimpleDescription(superConstructor);

    checkArguments(params, passedArguments, constructorName, superConstructor.getParameters());
    checkVarargs(constructorType, tree);
    if (checkPurityAnnotations && !infer) {
      // An anonymous class's arguments are passed to its super constructor.
      checkFunctionalArguments(TreeUtils.getSuperConstructor(tree), passedArguments);
    }

    List<AnnotatedTypeParameterBounds> paramBounds =
        CollectionsP.mapList(AnnotatedTypeVariable::getBounds, constructorType.getTypeVariables());

    checkTypeArguments(
        tree,
        paramBounds,
        typeargs,
        tree.getTypeArguments(),
        constructorName,
        superConstructor.getTypeParameters());

    boolean valid = validateTypeOf(tree);

    if (valid) {
      AnnotatedDeclaredType dt = atypeFactory.getAnnotatedType(tree);
      atypeFactory.getDependentTypesHelper().checkTypeForErrorExpressions(dt, tree);
      checkConstructorInvocation(dt, constructorType, tree);
    }
    // Do not call super, as that would observe the arguments without
    // a set assignment context.
    scan(tree.getEnclosingExpression(), p);
    scan(tree.getIdentifier(), p);
    scan(tree.getClassBody(), p);

    return null;
  }

  @Override
  public Void visitLambdaExpression(LambdaExpressionTree tree, Void p) {

    AnnotatedExecutableType functionType = atypeFactory.getFunctionTypeFromTree(tree);

    if (!(tree.getBody() instanceof BlockTree)) {
      // Check return type for single statement returns here.
      AnnotatedTypeMirror ret = functionType.getReturnType();
      if (ret.getKind() != TypeKind.VOID) {
        commonAssignmentCheck(ret, (ExpressionTree) tree.getBody(), "return");
      }
    }

    // Check parameters
    for (int i = 0; i < functionType.getParameterTypes().size(); ++i) {
      AnnotatedTypeMirror lambdaParameter =
          atypeFactory.getAnnotatedType(tree.getParameters().get(i));
      commonAssignmentCheck(
          lambdaParameter,
          functionType.getParameterTypes().get(i),
          tree.getParameters().get(i),
          "lambda.param",
          i);
    }

    // TODO: Postconditions?
    // https://github.com/typetools/checker-framework/issues/801

    checkLambdaSideEffectsOnly(tree);
    checkLambdaPurity(tree, functionType);

    return super.visitLambdaExpression(tree, p);
  }

  /**
   * If a {@code @SideEffectsOnly} annotation applies to the functional interface method that the
   * given lambda implements -- whether that method declares the annotation or inherits it -- checks
   * that the lambda's body side-effects at most the expressions that the annotation lists. Nothing
   * else checks a lambda's body against that annotation: unlike an overriding method, a lambda does
   * not inherit the annotation, and unlike a method reference, a lambda has no declaration to
   * compare the annotation against.
   *
   * <p>An expression that mentions the interface method's {@code this} is ignored. It denotes the
   * object that evaluating the lambda expression creates, and that object has no state that the
   * body can modify.
   *
   * <p>A lambda parameter that an expression names must be effectively final.
   *
   * <p>A lambda whose interface method is {@code @SideEffectFree} or {@code @Pure} is not checked.
   *
   * @param tree a lambda expression
   */
  protected void checkLambdaSideEffectsOnly(LambdaExpressionTree tree) {
    if (!checkPurityAnnotationsOption) {
      return;
    }
    ExecutableElement interfaceMethod = atypeFactory.getFunctionTypeFromTree(tree).getElement();
    // The interface method might inherit the annotation rather than declare it, and
    // `@SideEffectsOnly` is not inherited as an annotation, so `getDeclAnnotation` would not find
    // it; see `AnnotatedTypeFactory.getSideEffectsOnlyExpressionMap`.
    Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
        atypeFactory.getSideEffectsOnlyExpressionMap(interfaceMethod);
    if (seOnlyExpressionStrings == null
        || getPureOrSideEffectFreeAnnotation(interfaceMethod) != null) {
      return;
    }
    List<? extends VariableTree> lambdaParameters = tree.getParameters();
    if (interfaceMethod.getParameters().size() != lambdaParameters.size()) {
      // javac rejects a lambda whose arity differs from that of the interface method that the
      // lambda implements, so the parameters correspond one-to-one.
      throw new BugInCF(
          "lambda %s has %d parameters, but %s has %d",
          tree, lambdaParameters.size(), interfaceMethod, interfaceMethod.getParameters().size());
    }
    TreePath body = atypeFactory.getPath(tree.getBody());
    if (body == null) {
      // The body is not in the compilation unit that is being processed, so it cannot be checked.
      // This is the same conservative treatment that `visitMethod` gives a method body.
      return;
    }

    // Rewrite each of the interface method's formal parameters as the lambda's corresponding
    // parameter, which is what the lambda's body names it.
    JavaExpressionConverter converter =
        new JavaExpressionConverter() {
          @Override
          protected JavaExpression visitFormalParameter(FormalParameter parameter, Void unused) {
            return JavaExpression.fromVariableTree(lambdaParameters.get(parameter.getIndex() - 1));
          }
        };

    List<JavaExpression> seOnlyExpressions = new ArrayList<>(seOnlyExpressionStrings.size());
    for (Map.Entry<ExecutableElement, List<String>> entry : seOnlyExpressionStrings.entrySet()) {
      // The method whose `@SideEffectsOnly` annotation contains the expressions.  It is the
      // interface method, unless that method inherits the annotation.  An overriding method has
      // the same arity as the method it overrides, so the formal parameters still correspond
      // one-to-one to the lambda's parameters.
      ExecutableElement declaringMethod = entry.getKey();
      for (String st : entry.getValue()) {
        JavaExpression atDeclaration;
        try {
          // An expression is parsed in the scope of the method that declares it, which is not
          // necessarily the scope of `interfaceMethod`.
          atDeclaration = StringToJavaExpression.atMethodDecl(st, declaringMethod, checker);
        } catch (JavaExpressionParseException ex) {
          checker.reportOnce(getCurrentPath(), sideEffectsOnlyParseError(ex, declaringMethod, st));
          return;
        }
        if (atDeclaration.containsOfClass(ThisReference.class)) {
          continue;
        }
        JavaExpression seOnlyExpression = converter.convert(atDeclaration);
        if (!PurityUtils.isPure(atypeFactory, seOnlyExpression)) {
          checker.reportErrorOnce(tree, "purity.impure.sideeffectsonly", st);
          return;
        }
        checkSideEffectsOnlyParametersAreEffectivelyFinal(
            tree, seOnlyExpression, st, declaringMethod);
        seOnlyExpressions.add(seOnlyExpression);
      }
    }

    DisallowedSideEffects.checkSideEffectsOnly(
        body,
        seOnlyExpressions,
        checker,
        interfaceMethod.getSimpleName(),
        assumeSideEffectFree,
        assumePureGetters);
  }

  /**
   * If the functional interface method that the given lambda implements is annotated
   * {@code @SideEffectFree}, {@code @Deterministic}, or {@code @Pure}, checks the lambda's body
   * against that annotation.
   *
   * <p>Under {@code -Ainfer}, reports no error, but instead infers the purity of the functional
   * interface method from the lambda's body.
   *
   * <p>The analogous check for a method reference is {@link
   * OverrideChecker#checkMethodReferencePurity}.
   *
   * @param tree a lambda expression
   * @param functionType the type of the functional interface method that {@code tree} implements
   */
  protected void checkLambdaPurity(
      LambdaExpressionTree tree, AnnotatedExecutableType functionType) {
    ExecutableElement functionalMethod = functionType.getElement();
    EnumSet<PurityKind> purityKinds = PurityUtils.getPurityKinds(atypeFactory, functionalMethod);
    // Do not report errors while inferring.  The purity annotations on `functionalMethod` may
    // have been written by inference, which has not yet taken this lambda into account; the
    // code below does that.  The annotations are checked when the inference output is
    // type-checked.
    boolean needToCheck = checkPurityAnnotations && !infer && !purityKinds.isEmpty();
    if (!needToCheck && !infer) {
      // There is no work to do.
      return;
    }

    TreePath body = new TreePath(getCurrentPath(), tree.getBody());
    if (needToCheck) {
      PurityResult r =
          PurityChecker.checkPurity(
              body,
              atypeFactory,
              TreePathUtil.enclosingMethod(getCurrentPath()),
              atypeFactory.getProcessingEnv(),
              assumeSideEffectFree,
              assumeDeterministic,
              assumePureGetters);
      if (!r.isPure(purityKinds)) {
        reportPurityErrors(r, purityKinds);
      }
    }

    if (infer) {
      EnumSet<PurityKind> lambdaKinds =
          purityForInference(
                  Collections.singletonList(body), TreePathUtil.enclosingMethod(getCurrentPath()))
              .getKinds()
              .clone();
      inferFunctionalMethodPurity(functionalMethod, lambdaKinds, tree);
    }
  }

  /**
   * Records in whole-program inference the purity of the given functional interface method, and of
   * each method that it overrides, as constrained by a lambda or a method reference that implements
   * it. Whole-program inference lubs the recorded purity with the purity that it already has for
   * each method. The lambda or method reference constrains the functional method's purity just as
   * an overriding method does; see the treatment of overridden methods in {@link
   * #checkPurityAnnotations}.
   *
   * @param functionalMethod a functional interface method
   * @param implementationKinds the purity kinds of a lambda or a method reference that implements
   *     {@code functionalMethod}; this method modifies it
   * @param tree the lambda or method reference; used for diagnostics
   */
  private void inferFunctionalMethodPurity(
      ExecutableElement functionalMethod, EnumSet<PurityKind> implementationKinds, Tree tree) {
    if (functionalMethod.getReturnType().getKind() == TypeKind.VOID) {
      implementationKinds.remove(PurityKind.DETERMINISTIC);
    }
    WholeProgramInference wpi = atypeFactory.getWholeProgramInference();
    if (wpi == null) {
      throw new BugInCF("No WPI while inferring purity of " + tree);
    }
    // Do not infer a kind that would newly constrain the arguments at call sites.
    implementationKinds = kindsSafeToInfer(functionalMethod, implementationKinds);
    inferPurityAnno(implementationKinds, wpi, functionalMethod);
    for (ExecutableElement overriddenElt :
        ElementUtils.getOverriddenMethods(functionalMethod, types)) {
      // A call to the overridden method may pass an argument that a call to `functionalMethod`
      // may not, so the kinds that are safe to infer depend on the method.
      inferPurityAnno(kindsSafeToInfer(overriddenElt, implementationKinds), wpi, overriddenElt);
    }
  }

  @Override
  public Void visitMemberReference(MemberReferenceTree tree, Void p) {
    this.checkMethodReferenceAsOverride(tree, p);
    if (infer) {
      inferMethodReferencePurity(tree);
    }
    return super.visitMemberReference(tree, p);
  }

  /**
   * Records in whole-program inference the purity of the functional interface method that the given
   * method reference implements, as constrained by the purity annotations of the referenced method.
   * This is the analogue, for a method reference, of the inference that {@link #checkLambdaPurity}
   * performs for a lambda.
   *
   * <p>This method does not depend on {@link #checkMethodReferenceAsOverride}, which skips some
   * method references. Inference must account for every method reference, or else it could infer
   * that the functional interface method is purer than one of its implementations.
   *
   * @param tree a method reference
   */
  private void inferMethodReferencePurity(MemberReferenceTree tree) {
    ExecutableElement functionalMethod =
        TreeUtils.findFunction(tree, atypeFactory.getProcessingEnv());
    // Like `purityForInference`, ignore the -Aassume* command-line options.
    inferFunctionalMethodPurity(functionalMethod, referencedMethodPurityKinds(tree), tree);
  }

  /**
   * Checks that the type of the return expression is a subtype of the enclosing method's required
   * return type. If not, it issues a "return" error.
   */
  @Override
  public Void visitReturn(ReturnTree tree, Void p) {
    // Don't try to check return expressions for void methods.
    if (tree.getExpression() == null) {
      return super.visitReturn(tree, p);
    }

    // boilerplate
    long startMillis = System.currentTimeMillis();
    Tree startSlowTypeCheckingTree = slowTypecheckingTree;

    Tree enclosing = TreePathUtil.enclosingMethodOrLambda(getCurrentPath());

    AnnotatedTypeMirror declaredReturnType = null;
    if (enclosing instanceof MethodTree enclosingMethod) {
      boolean valid = validateTypeOf(enclosingMethod);
      if (valid) {
        declaredReturnType = atypeFactory.getMethodReturnType(enclosingMethod, tree);
      }
    } else {
      AnnotatedExecutableType result =
          atypeFactory.getFunctionTypeFromTree((LambdaExpressionTree) enclosing);
      declaredReturnType = result.getReturnType();
    }

    if (declaredReturnType != null) {
      commonAssignmentCheck(declaredReturnType, tree.getExpression(), "return");
    }
    Void result = super.visitReturn(tree, p);

    checkSlowTypechecking(tree, startSlowTypeCheckingTree, startMillis);

    return result;
  }

  /**
   * Ensures that the annotation arguments comply with their declarations. This needs some special
   * casing, as annotation arguments form special trees.
   */
  @Override
  public Void visitAnnotation(AnnotationTree tree, Void p) {
    List<? extends ExpressionTree> args = tree.getArguments();
    if (args.isEmpty()) {
      // Nothing to do if there are no annotation arguments.
      return null;
    }

    TypeElement annoType = (TypeElement) TreeInfo.symbol((JCTree) tree.getAnnotationType());

    Name annoName = annoType.getQualifiedName();
    if (annoName.contentEquals(DefaultQualifier.class.getName())
        || annoName.contentEquals(SuppressWarnings.class.getName())) {
      // Skip these two annotations, as we don't care about the arguments to them.
      return null;
    }

    List<ExecutableElement> methods = ElementFilter.methodsIn(annoType.getEnclosedElements());
    // Mapping from argument simple name to its annotated type.
    Map<String, AnnotatedTypeMirror> annoTypes = ArrayMap.newArrayMapOrHashMap(methods.size());
    for (ExecutableElement meth : methods) {
      AnnotatedExecutableType exeatm = atypeFactory.getAnnotatedType(meth);
      AnnotatedTypeMirror retty = exeatm.getReturnType();
      annoTypes.put(meth.getSimpleName().toString(), retty);
    }

    for (ExpressionTree arg : args) {
      if (!(arg instanceof AssignmentTree at)) {
        // TODO: when can this happen?
        continue;
      }

      // Ensure that we never ask for the annotated type of an annotation, because
      // we don't have a type for annotations.
      if (at.getExpression().getKind() == Tree.Kind.ANNOTATION) {
        visitAnnotation((AnnotationTree) at.getExpression(), p);
        continue;
      }
      if (at.getExpression() instanceof NewArrayTree nat) {
        boolean isAnno = false;
        for (ExpressionTree init : nat.getInitializers()) {
          if (init.getKind() == Tree.Kind.ANNOTATION) {
            visitAnnotation((AnnotationTree) init, p);
            isAnno = true;
          }
        }
        if (isAnno) {
          continue;
        }
      }

      AnnotatedTypeMirror expected = annoTypes.get(at.getVariable().toString());
      AnnotatedTypeMirror actual = atypeFactory.getAnnotatedType(at.getExpression());
      if (expected.getKind() != TypeKind.ARRAY) {
        // Expected is not an array -> direct comparison.
        commonAssignmentCheck(expected, actual, at.getExpression(), "annotation");
      } else if (actual.getKind() == TypeKind.ARRAY) {
        // Both actual and expected are arrays.
        commonAssignmentCheck(expected, actual, at.getExpression(), "annotation");
      } else {
        // The declaration is an array type, but just a single element is given.
        commonAssignmentCheck(
            ((AnnotatedArrayType) expected).getComponentType(),
            actual,
            at.getExpression(),
            "annotation");
      }
    }
    return null;
  }

  @Override
  public Void visitConditionalExpression(ConditionalExpressionTree tree, Void p) {
    if (TreeUtils.isPolyExpression(tree)) {
      // From the JLS:
      // A poly reference conditional expression is compatible with a target type T if its
      // second and third operand expressions are compatible with T.  In the Checker
      // Framework this check happens in #commonAssignmentCheck.
      return super.visitConditionalExpression(tree, p);
    }

    // If the computation of the type of the ConditionalExpressionTree in
    // org.checkerframework.framework.type.TypeFromTree.TypeFromExpression.visitConditionalExpression(ConditionalExpressionTree,
    // AnnotatedTypeFactory) is correct, the following checks are redundant. However, let's add
    // another failsafe guard and do the checks.
    AnnotatedTypeMirror cond = atypeFactory.getAnnotatedType(tree);
    this.commonAssignmentCheck(cond, tree.getTrueExpression(), "conditional");
    this.commonAssignmentCheck(cond, tree.getFalseExpression(), "conditional");
    return super.visitConditionalExpression(tree, p);
  }

  /**
   * This method validates the type of the switch expression. It issues an error if the type of a
   * value that the switch expression can result in is not a subtype of the switch type.
   *
   * <p>If a subclass overrides this method, it must call {@code super.scan(switchExpressionTree,
   * null)} so that the blocks and statements in the cases are checked.
   *
   * @param switchExpressionTree a {@code SwitchExpressionTree}
   * @param unused not used
   * @return void
   */
  @Override
  public Void visitSwitchExpression(SwitchExpressionTree switchExpressionTree, Void unused) {

    // boilerplate
    long startMillis = System.currentTimeMillis();
    Tree startSlowTypeCheckingTree = slowTypecheckingTree;

    boolean valid = validateTypeOf(switchExpressionTree);
    if (valid) {
      AnnotatedTypeMirror switchType = atypeFactory.getAnnotatedType(switchExpressionTree);
      SwitchExpressionScanner<Void, Void> scanner =
          new FunctionalSwitchExpressionScanner<>(
              (ExpressionTree valueTree, Void unused2) -> {
                BaseTypeVisitor.this.commonAssignmentCheck(
                    switchType, valueTree, "switch.expression");
                return null;
              },
              (r1, r2) -> null);

      scanner.scanSwitchExpression(switchExpressionTree, null);
    }
    super.visitSwitchExpression(switchExpressionTree, null);

    checkSlowTypechecking(switchExpressionTree, startSlowTypeCheckingTree, startMillis);
    return null;
  }

  // **********************************************************************
  // Check for illegal re-assignment
  // **********************************************************************

  /** Performs an assignability check. */
  @Override
  public Void visitUnary(UnaryTree tree, Void p) {
    Tree.Kind treeKind = tree.getKind();
    if (treeKind == Tree.Kind.PREFIX_DECREMENT
        || treeKind == Tree.Kind.PREFIX_INCREMENT
        || treeKind == Tree.Kind.POSTFIX_DECREMENT
        || treeKind == Tree.Kind.POSTFIX_INCREMENT) {
      // Check the assignment that occurs at the increment/decrement. i.e.:
      // exp = exp + 1 or exp = exp - 1
      AnnotatedTypeMirror varType = atypeFactory.getAnnotatedTypeLhs(tree.getExpression());
      AnnotatedTypeMirror valueType;
      if (treeKind == Tree.Kind.POSTFIX_DECREMENT || treeKind == Tree.Kind.POSTFIX_INCREMENT) {
        // For postfixed increments or decrements, the type of the tree the type of the
        // expression before 1 is added or subtracted. So, use a special method to get the
        // type after 1 has been added or subtracted.
        valueType = atypeFactory.getAnnotatedTypeRhsUnaryAssign(tree);
      } else {
        // For prefixed increments or decrements, the type of the tree the type of the
        // expression after 1 is added or subtracted. So, its type can be found using the
        // usual method.
        valueType = atypeFactory.getAnnotatedType(tree);
      }
      String errorKey =
          (treeKind == Tree.Kind.PREFIX_INCREMENT || treeKind == Tree.Kind.POSTFIX_INCREMENT)
              ? "unary.increment"
              : "unary.decrement";
      commonAssignmentCheck(varType, valueType, tree, errorKey);
    }
    return super.visitUnary(tree, p);
  }

  /** Performs an assignability check. */
  @Override
  public Void visitCompoundAssignment(CompoundAssignmentTree tree, Void p) {
    // If tree is the tree representing the compounds assignment s += expr,
    // Then this method should check whether s + expr can be assigned to s,
    // but the "s + expr" tree does not exist.  So instead, check that
    // s += expr can be assigned to s.
    commonAssignmentCheck(tree.getVariable(), tree, "compound.assignment");
    return super.visitCompoundAssignment(tree, p);
  }

  // **********************************************************************
  // Check for invalid types inserted by the user
  // **********************************************************************

  @Override
  public Void visitNewArray(NewArrayTree tree, Void p) {
    boolean valid = validateTypeOf(tree);

    if (valid && tree.getType() != null) {
      AnnotatedArrayType arrayType = atypeFactory.getAnnotatedType(tree);
      atypeFactory.getDependentTypesHelper().checkTypeForErrorExpressions(arrayType, tree);
      if (tree.getInitializers() != null) {
        checkArrayInitialization(arrayType.getComponentType(), tree.getInitializers());
      }
    }

    return super.visitNewArray(tree, p);
  }

  /**
   * If the lint option "cast:redundant" is set, this method issues a warning if the cast is
   * redundant.
   */
  protected void checkTypecastRedundancy(TypeCastTree typeCastTree) {
    if (!checker.getLintOption("cast:redundant", false)) {
      return;
    }

    AnnotatedTypeMirror castType = atypeFactory.getAnnotatedType(typeCastTree);
    AnnotatedTypeMirror exprType = atypeFactory.getAnnotatedType(typeCastTree.getExpression());

    if (castType.equals(exprType)) {
      checker.reportWarning(typeCastTree, "cast.redundant", castType);
    }
  }

  /**
   * Issues a warning if the given explicitly-written typecast is unsafe. Does nothing if the lint
   * option "cast:unsafe" is not set. Only primary qualifiers are checked unless the command line
   * option "checkCastElementType" is supplied.
   *
   * @param typeCastTree an explicitly-written typecast
   */
  protected void checkTypecastSafety(TypeCastTree typeCastTree) {
    if (!checker.getLintOption("cast:unsafe", true)) {
      return;
    }
    AnnotatedTypeMirror castType =
        checkCastElementType
            ? getUncapturedCastType(typeCastTree)
            : atypeFactory.getAnnotatedType(typeCastTree);
    AnnotatedTypeMirror exprType = atypeFactory.getAnnotatedType(typeCastTree.getExpression());
    boolean reported = false;
    for (AnnotationMirror top : atypeFactory.getQualifierParameterHierarchies(castType)) {
      if (!isTypeCastSafeInvariant(castType, exprType, top)) {
        checker.reportError(
            typeCastTree,
            "invariant.cast.unsafe",
            exprType.toString(true),
            castType.toString(true));
      }
      reported = true; // don't issue cast unsafe warning.
    }

    // Don't call TypeHierarchy#isSubtype(exprType, castType) because the underlying Java types
    // will not be in the correct subtyping relationship if this is a downcast.
    if (!reported && !isTypeCastSafe(castType, exprType)) {
      checker.reportWarning(
          typeCastTree, "cast.unsafe", exprType.toString(true), castType.toString(true));
    }
  }

  /**
   * Returns the annotated type that {@code typeCastTree} casts to, before capture conversion: each
   * wildcard type argument is a wildcard, not a captured type variable. Its primary annotations are
   * those of the cast expression.
   *
   * @param typeCastTree a typecast
   * @return the annotated type that {@code typeCastTree} casts to, before capture conversion
   */
  private AnnotatedTypeMirror getUncapturedCastType(TypeCastTree typeCastTree) {
    // The type of the cast expression is the capture of the cast type (JLS 15.16): each of its
    // wildcard type arguments is a captured type variable.  The uncaptured type has the type
    // arguments as written.  It is computed from the cast expression rather than from the type
    // tree `typeCastTree.getType()`, so that (as for the captured type) tree annotators such as
    // PropagationTreeAnnotator set its primary annotations, and the defaults are those of the
    // lexical scope of the cast.  The defaults of a type tree are those of the declaration of a
    // member select, such as `Outer<String>.Inner`, and the checker-wide defaults for an annotated
    // type tree, such as `@NonNull Outer<String>`.
    AnnotatedTypeMirror uncapturedCastType = atypeFactory.getUncapturedAnnotatedType(typeCastTree);
    if (uncapturedCastType.getKind() != TypeKind.DECLARED) {
      return atypeFactory.getAnnotatedType(typeCastTree);
    }
    return uncapturedCastType;
  }

  /**
   * Returns true if the cast is safe.
   *
   * <p>Only primary qualifiers are checked unless the command line option "checkCastElementType" is
   * supplied. With that option, the qualifiers on type arguments and array components are also
   * checked, and an unchecked cast (JLS 5.1.6.2) is never safe. For example, a cast from {@code
   * Object} to {@code T extends Number} is unchecked, because the run-time check verifies only
   * {@code Number}. Otherwise, a type variable stands for its upper bound.
   *
   * @param castType annotated type of the cast
   * @param exprType annotated type of the expression being cast
   * @return true if the type cast is safe, false otherwise
   */
  protected boolean isTypeCastSafe(AnnotatedTypeMirror castType, AnnotatedTypeMirror exprType) {

    TypeKind castTypeKind = castType.getKind();
    if (castTypeKind == TypeKind.DECLARED) {
      // Don't issue an error if the annotations are equivalent to the qualifier upper bound
      // of the type.
      AnnotatedDeclaredType castDeclared = (AnnotatedDeclaredType) castType;
      AnnotationMirrorSet bounds =
          atypeFactory.getTypeDeclarationBounds(castDeclared.getUnderlyingType());

      if (AnnotationUtils.areSame(castDeclared.getPrimaryAnnotations(), bounds)) {
        if (!checkCastElementType) {
          return true;
        }
        // Every value of the class has the qualifier upper bound, so the primary qualifiers of
        // the cast are safe, but the type arguments might not be.  Give the expression type the
        // primary qualifiers of the cast type, so that isCastSafeIncludingElementTypes compares
        // only the type arguments and array components.  For example, if class Trusted is
        // declared @Untainted, then a cast from @Tainted Object to @Untainted Trusted is safe.
        AnnotatedTypeMirror exprTypeWithCastQualifiers = exprType.deepCopy();
        exprTypeWithCastQualifiers.replaceAnnotations(castDeclared.getPrimaryAnnotations());
        return isCastSafeIncludingElementTypes(castType, exprTypeWithCastQualifiers);
      }
    }

    AnnotationMirrorSet castAnnos;
    AnnotatedTypeMirror newCastType;
    TypeMirror newCastTM;
    if (!checkCastElementType) {
      // checkCastElementType option wasn't specified, so only check effective annotations.
      castAnnos = castType.getAnnotations();
      newCastType = castType;
      newCastTM = newCastType.getUnderlyingType();
    } else {
      if (castTypeKind == TypeKind.TYPEVAR) {
        newCastType = ((AnnotatedTypeVariable) castType).getUpperBound();
      } else {
        newCastType = castType;
      }
      newCastTM = newCastType.getUnderlyingType();
      AnnotatedTypeMirror newExprType;
      if (exprType.getKind() == TypeKind.TYPEVAR) {
        newExprType = ((AnnotatedTypeVariable) exprType).getUpperBound();
      } else {
        newExprType = exprType;
      }
      TypeMirror newExprTM = newExprType.getUnderlyingType();

      if (!isCastSafeIncludingElementTypes(castType, exprType)) {
        return false;
      }
      if (castTypeKind == TypeKind.TYPEVAR && exprType.getKind() == TypeKind.TYPEVAR) {
        // If both the cast type and the casted expression are type variables, then check
        // the bounds.
        AnnotationMirrorSet lowerBoundAnnotationsCast =
            AnnotatedTypes.findEffectiveLowerBoundAnnotations(qualHierarchy, castType);
        AnnotationMirrorSet lowerBoundAnnotationsExpr =
            AnnotatedTypes.findEffectiveLowerBoundAnnotations(qualHierarchy, exprType);
        return qualHierarchy.isSubtypeShallow(
                lowerBoundAnnotationsExpr, newExprTM, lowerBoundAnnotationsCast, newCastTM)
            && typeHierarchy.isSubtypeShallowEffective(exprType, castType);
      }
      if (castTypeKind == TypeKind.TYPEVAR) {
        // If the cast type is a type var, but the expression is not, then check that the
        // type of the expression is a subtype of the lower bound.
        castAnnos = AnnotatedTypes.findEffectiveLowerBoundAnnotations(qualHierarchy, castType);
      } else {
        castAnnos = castType.getPrimaryAnnotations();
      }
    }

    AnnotatedTypeMirror exprTypeWidened = atypeFactory.getWidenedType(exprType, castType);
    return qualHierarchy.isSubtypeShallow(
        exprTypeWidened.getAnnotations(),
        exprTypeWidened.getUnderlyingType(),
        castAnnos,
        newCastTM);
  }

  /**
   * Returns true if the cast from {@code exprType} to {@code castType} is safe, taking into account
   * the qualifiers on type arguments and array components. An unchecked cast to a type variable,
   * such as {@code (T) o} for an {@code Object o}, is unsafe, because the run-time check does not
   * verify the type that instantiates the type variable. Otherwise, a type variable stands for its
   * upper bound, and a primitive {@code exprType} cast to a reference type stands for its boxed
   * type.
   *
   * <p>If {@code castType} is an intersection, this method returns whether the cast to every bound
   * of {@code castType} is safe, because the value must have the type of every bound. Otherwise,
   * the <em>expression bounds</em> are the bounds of {@code exprType} if it is an intersection, and
   * {@code exprType} itself otherwise; the value has the type of every expression bound. This
   * method returns true if all of the following hold:
   *
   * <ul>
   *   <li>Some expression bound has a checked Java cast to {@code castType} (JLS 5.1.6.2). The
   *       run-time check of an unchecked cast does not verify its type arguments.
   *   <li>Every expression bound whose Java type is a subtype of the Java type of {@code castType}
   *       (an upcast) is a subtype of {@code castType}.
   *   <li>Every expression bound whose erasure is a supertype of the erasure of {@code castType} (a
   *       downcast) is a subtype of the supertype of {@code castType} that has the same erasure as
   *       the expression bound. For example, a cast from {@code Collection<@Nullable String>} to
   *       {@code List<@NonNull String>} is unsafe, because {@code Collection<@Nullable String>} is
   *       not a subtype of {@code Collection<@NonNull String>}. This comparison permits a type
   *       argument that the declaration of a class fixes to correspond to a type variable or a
   *       wildcard; see {@link #isSubtypeWithFixedTypeArguments}.
   *   <li>For every other expression bound, whose Java type is unrelated to that of {@code
   *       castType} (as in a cast between two unrelated interfaces), {@link
   *       #isSidecastSafeIncludingTypeArguments} holds.
   *   <li>Every unchecked type argument of {@code castType} contains every type that its type
   *       parameter permits; see {@link #uncheckedTypeArgumentsContainAllPermittedTypes}.
   * </ul>
   *
   * <p>In the subtype tests above, the type arguments of enclosing types are also compared, as in
   * {@code Outer<@Nullable String>.Inner} and {@code Outer<@NonNull String>.Inner}.
   *
   * <p>In the test for a downcast, a type argument that is declared {@link
   * org.checkerframework.framework.qual.Covariant} is compared as {@link
   * CovariantTypeArgumentComparison#UPPER_BOUND} describes, not covariantly.
   *
   * <p>The primary qualifiers of an expression bound whose Java type is unrelated to that of {@code
   * castType} (as in a cast between two unrelated interfaces) are not compared, but the primary
   * qualifiers of the components of such array types are.
   *
   * @param castType an annotated type that an expression is cast to, without capture conversion
   * @param exprType the annotated type of the expression
   * @return true if the cast from {@code exprType} to {@code castType} is safe, taking into account
   *     the qualifiers on type arguments and array components
   */
  private boolean isCastSafeIncludingElementTypes(
      AnnotatedTypeMirror castType, AnnotatedTypeMirror exprType) {
    if (castType.getKind() == TypeKind.TYPEVAR
        && !types.isSubtype(exprType.getUnderlyingType(), castType.getUnderlyingType())
        && TypesUtils.isUncheckedCast(
            exprType.getUnderlyingType(),
            castType.getUnderlyingType(),
            atypeFactory.getProcessingEnv())) {
      // The run-time check verifies only the erasure of the type variable, not the type that
      // instantiates it.  Classify the cast before replacing the type variable by its upper bound,
      // because a cast to the upper bound might be checked.  An upcast is never unchecked; testing
      // for it first means that this method never relies on javac's unchecked lint for an upcast,
      // which javac reports for some intersection types.
      return false;
    }
    while (castType.getKind() == TypeKind.TYPEVAR) {
      castType = ((AnnotatedTypeVariable) castType).getUpperBound();
    }
    while (exprType.getKind() == TypeKind.TYPEVAR) {
      exprType = ((AnnotatedTypeVariable) exprType).getUpperBound();
    }
    // Erasing an intersection keeps only its first bound, so the checks below would ignore the
    // other bounds.  Examining one bound at a time also avoids javac reporting an unchecked cast
    // whenever the first bound of an intersection expression type is generic, even for an upcast.
    if (castType.getKind() == TypeKind.INTERSECTION) {
      for (AnnotatedTypeMirror bound : ((AnnotatedIntersectionType) castType).getBounds()) {
        if (!isCastSafeIncludingElementTypes(bound, exprType)) {
          return false;
        }
      }
      return true;
    }
    if (exprType.getKind().isPrimitive() && !castType.getKind().isPrimitive()) {
      exprType = atypeFactory.getBoxedType((AnnotatedPrimitiveType) exprType);
    }
    List<? extends AnnotatedTypeMirror> exprBounds =
        exprType.getKind() == TypeKind.INTERSECTION
            ? ((AnnotatedIntersectionType) exprType).getBounds()
            : Collections.singletonList(exprType);
    TypeMirror castTM = castType.getUnderlyingType();
    // A cast from an expression bound itself can be checked even if the cast from each of its
    // unchecked cast sources is unchecked, as for the cast from T[] to T[].
    List<TypeMirror> castSources = new ArrayList<>();
    for (AnnotatedTypeMirror exprBound : exprBounds) {
      castSources.add(exprBound.getUnderlyingType());
    }
    castSources.addAll(uncheckedCastSources(exprType.getUnderlyingType()));
    boolean isUncheckedFromEveryBound = true;
    for (TypeMirror exprBoundTM : castSources) {
      if (!TypesUtils.isUncheckedCast(exprBoundTM, castTM, atypeFactory.getProcessingEnv())) {
        isUncheckedFromEveryBound = false;
        break;
      }
    }
    if (isUncheckedFromEveryBound) {
      return false;
    }
    // This method returns false unless the downcast from every expression bound passes its
    // invariant comparisons, so a type parameter that one expression bound determines is
    // determined in the downcast from every expression bound.
    Set<Element> determinedByExpressionBounds =
        exprBounds.size() == 1
            ? Collections.emptySet()
            : invariantlyDeterminedByDowncasts(exprBounds, castType);
    for (AnnotatedTypeMirror exprBound : exprBounds) {
      if (!isCastFromExpressionBoundSafe(exprBound, castType, determinedByExpressionBounds)) {
        return false;
      }
    }
    return uncheckedTypeArgumentsContainAllPermittedTypes(castType, exprType.getUnderlyingType());
  }

  /**
   * Returns the type parameters of the class of {@code castType} that the invariant type arguments
   * of some of {@code exprBounds} determine in a downcast; see {@link
   * #invariantlyDeterminedCastTypeParameters}. Only an expression bound whose erasure is a proper
   * supertype of that of {@code castType}, or is the same as it, contributes.
   *
   * <p>For example, if {@code Both<E>} extends both {@code View<E>}, whose type parameter is
   * declared {@link org.checkerframework.framework.qual.Covariant}, and the invariant {@code
   * Exact<E>}, then the expression bound {@code Exact<@Nullable String>} determines {@code E} in a
   * cast to {@code Both<@Nullable String>}, so the covariant type argument of the expression bound
   * {@code View<@Nullable String>} need not contain every subtype of {@code @Nullable String}.
   *
   * <p>If an expression bound and {@code castType} are arrays, this method compares their component
   * types, removing array levels from both while both are arrays. The result then consists of type
   * parameters of the class of the innermost component type of {@code castType}.
   *
   * @param exprBounds the bounds of the type of a casted expression, or the results of {@link
   *     #annotatedArrayCastSources} for an array bound; none is a type variable or an intersection
   * @param castType the type of a cast; not a type variable or intersection
   * @return the type parameters of the class of the innermost component type of {@code castType}
   *     that the invariant type arguments of some of {@code exprBounds} determine
   */
  private Set<Element> invariantlyDeterminedByDowncasts(
      List<? extends AnnotatedTypeMirror> exprBounds, AnnotatedTypeMirror castType) {
    Set<Element> result = new HashSet<>();
    for (AnnotatedTypeMirror exprBound : exprBounds) {
      AnnotatedTypeMirror exprComponent = exprBound;
      AnnotatedTypeMirror castComponent = castType;
      while (exprComponent.getKind() == TypeKind.ARRAY
          && castComponent.getKind() == TypeKind.ARRAY) {
        exprComponent = ((AnnotatedArrayType) exprComponent).getComponentType();
        castComponent = ((AnnotatedArrayType) castComponent).getComponentType();
      }
      if (exprComponent.getKind() != TypeKind.DECLARED
          || castComponent.getKind() != TypeKind.DECLARED) {
        continue;
      }
      TypeMirror exprComponentTM = exprComponent.getUnderlyingType();
      TypeMirror castComponentTM = castComponent.getUnderlyingType();
      // An expression bound of the same class as castComponent determines the type parameters
      // too: isCastFromExpressionBoundSafe compares it with castType, invariantly at each invariant
      // type argument.
      if (types.isSameType(types.erasure(exprComponentTM), types.erasure(castComponentTM))
          || (!types.isSubtype(exprComponentTM, castComponentTM)
              && TypesUtils.isErasedSubtype(castComponentTM, exprComponentTM, types))) {
        result.addAll(invariantlyDeterminedCastTypeParameters(castComponent, exprComponent));
      }
    }
    return result;
  }

  /**
   * Returns true if the qualifiers of the expression bound {@code exprBound} are compatible with
   * those of {@code castType}; see {@link #isCastSafeIncludingElementTypes}.
   *
   * <p>If the Java type of {@code exprBound} is neither a subtype nor an erased supertype of that
   * of {@code castType}, and {@code exprBound} is an array whose innermost component type is a type
   * variable or an intersection, then this method compares each of the arrays that {@link
   * #annotatedArrayCastSources} returns for {@code exprBound}. {@link
   * #uncheckedTypeArgumentsContainAllPermittedTypes} treats the bounds of such a component type as
   * checking the type arguments of {@code castType}, so their qualifiers must be compared. For
   * example, if {@code T extends Runnable & Collection<@Nullable String>}, the erasure {@code
   * Runnable[]} of {@code T[]} is unrelated to {@code ArrayList<@NonNull String>[]}, but {@code
   * Collection<@Nullable String>[]} is an erased supertype of it and is not compatible with it.
   * Only the arrays whose Java types are related to that of {@code castType} are compared this way.
   * For such an array {@code exprBound}, and for any other {@code exprBound} whose Java type is
   * unrelated to that of {@code castType}, {@link #isSidecastSafeIncludingTypeArguments} must also
   * hold. Likewise, if {@code exprBound} is an array whose innermost component type is a type
   * variable or an intersection and whose Java type is a subtype of that of {@code castType}, this
   * method also compares each of those arrays whose Java type is a subtype of that of {@code
   * castType}. If the Java type of such an {@code exprBound} is an erased supertype of that of
   * {@code castType}, then {@link #isCastSafeIncludingElementTypes} must also hold for the
   * component types, because a bound of the component type can be unrelated to {@code castType}.
   *
   * @param exprBound the type of the casted expression, or a bound of it if it is an intersection;
   *     not a type variable or intersection
   * @param castType an annotated type that an expression is cast to; not a type variable or
   *     intersection
   * @param determinedByOtherBounds the type parameters of the class of {@code castType} that the
   *     invariant type arguments of other expression bounds determine; see {@link
   *     #invariantlyDeterminedByDowncasts}
   * @return true if the qualifiers of {@code exprBound} are compatible with those of {@code
   *     castType}
   */
  private boolean isCastFromExpressionBoundSafe(
      AnnotatedTypeMirror exprBound,
      AnnotatedTypeMirror castType,
      Set<Element> determinedByOtherBounds) {
    TypeMirror castTM = castType.getUnderlyingType();
    TypeMirror exprBoundTM = exprBound.getUnderlyingType();
    if (types.isSubtype(exprBoundTM, castTM)) {
      if (!typeHierarchy.isSubtype(exprBound, castType)) {
        return false;
      }
      if (exprBound.getKind() == TypeKind.ARRAY
          && hasTypeVariableOrIntersectionInnermostComponent((AnnotatedArrayType) exprBound)) {
        // TypeHierarchy#isSubtype compares only the primary qualifiers of the bounds of a type
        // variable with an interface, but uncheckedTypeArgumentsContainAllPermittedTypes treats
        // such a bound as checking the type arguments of castType.  So compare each array of a
        // bound that is a subtype of castType.  For example, if T extends Serializable &
        // Collection<@Nullable String>, then T[] is not compatible with
        // Collection<@NonNull String>[], because Collection<@Nullable String>[] is not.  Do not
        // view exprBound itself as castType:  AnnotatedTypes.castedAsSuper cannot view an
        // intersection one of whose bounds is a type variable, such as the upper bound `T &
        // Runnable` of a captured type variable, as a declared type.
        for (AnnotatedTypeMirror source : annotatedArrayCastSources(exprBound)) {
          if (types.isSubtype(source.getUnderlyingType(), castTM)
              && (!typeHierarchy.isSubtype(source, castType)
                  || !areUpcastEnclosingTypeArgumentsContained(
                      source, castType, determinedByOtherBounds))) {
            return false;
          }
        }
        return true;
      }
      // TypeHierarchy#isSubtype does not compare the type arguments of enclosing types.
      return areUpcastEnclosingTypeArgumentsContained(exprBound, castType, determinedByOtherBounds);
    } else if (TypesUtils.isErasedSubtype(castTM, exprBoundTM, types)) {
      // TypeHierarchy#isSubtype requires the Java type of its first argument to be a subtype of
      // the Java type of its second argument, so compare exprBound to the supertype of castType
      // that has the same erasure as exprBound.
      AnnotatedTypeMirror castTypeAsExprBound =
          AnnotatedTypes.castedAsSuper(atypeFactory, castType, exprBound);
      if (!isSubtypeWithFixedTypeArguments(
          exprBound,
          withDeterminedCovariantTypeArgumentsOf(
              exprBound, castTypeAsExprBound, castType, determinedByOtherBounds))) {
        return false;
      }
      // uncheckedTypeArgumentsContainAllPermittedTypes treats the type arguments of castType
      // that castTypeAsExprBound determines as checked, so compare them invariantly, or, for a
      // covariant type argument, compare them as UPPER_BOUND does.  For arrays, as in a cast from
      // View<@NonNull String>[] to ViewB<@Nullable String>[], compare the innermost component
      // types:  TypeHierarchy#isSubtype compared the array levels, but it compared a covariant
      // type argument of the components covariantly.
      if (!areInnermostComponentTypeArgumentsContained(
          exprBound,
          castTypeAsExprBound,
          castType,
          determinedByOtherBounds,
          CovariantTypeArgumentComparison.UPPER_BOUND)) {
        return false;
      }
      // The erasure of an array of a type variable or intersection depends only on the first bound
      // of its component type, and the comparisons above ignore a bound that is unrelated to
      // castType.  For example, if X extends First & A<@Nullable String>, and Fixed extends First
      // and Shared<@NonNull String>, where A<T> extends Shared<T>, then a cast from X[] to Fixed[]
      // is a downcast from First[], but no component is both an A<@Nullable String> and a Fixed.
      // The cast of the components compares every bound.
      return exprBound.getKind() != TypeKind.ARRAY
          || castType.getKind() != TypeKind.ARRAY
          || !hasTypeVariableOrIntersectionInnermostComponent((AnnotatedArrayType) exprBound)
          || isCastSafeIncludingElementTypes(
              ((AnnotatedArrayType) castType).getComponentType(),
              ((AnnotatedArrayType) exprBound).getComponentType());
    } else if (exprBound.getKind() == TypeKind.ARRAY
        && hasTypeVariableOrIntersectionInnermostComponent((AnnotatedArrayType) exprBound)) {
      List<AnnotatedTypeMirror> sources = annotatedArrayCastSources(exprBound);
      // This method returns false unless the cast from every compared source passes its invariant
      // comparisons, so a type parameter that one source determines is determined in the cast from
      // every source.  For example, if T extends Runnable & View<@Nullable String> &
      // Exact<@Nullable String>, then Exact<@Nullable String>[] determines the type parameter of
      // Both<@Nullable String>[] in the comparison of View<@Nullable String>[].
      // invariantlyDeterminedByDowncasts uses only sources that are compared below.
      Set<Element> determinedBySources = new HashSet<>(determinedByOtherBounds);
      if (sources.size() > 1) {
        determinedBySources.addAll(invariantlyDeterminedByDowncasts(sources, castType));
      }
      for (AnnotatedTypeMirror source : sources) {
        TypeMirror sourceTM = source.getUnderlyingType();
        // A source whose Java type is unrelated to that of castType, such as Runnable[] above, is
        // not compared:  isSidecastSafeIncludingTypeArguments would treat the cast of its
        // components as unchecked, and so unsafe, although another source checks the cast.  The
        // return statement compares exprBound itself instead.
        if ((types.isSubtype(sourceTM, castTM)
                || TypesUtils.isErasedSubtype(castTM, sourceTM, types))
            && !isCastFromExpressionBoundSafe(source, castType, determinedBySources)) {
          return false;
        }
      }
      return isSidecastSafeIncludingTypeArguments(castType, exprBound);
    } else if (!isSidecastSafeIncludingTypeArguments(castType, exprBound)) {
      return false;
    }
    return true;
  }

  /**
   * Returns true if the type arguments of the enclosing types within {@code exprBound}, viewed as
   * an instance of the class of {@code castType}, are compatible with those of {@code castType}.
   * {@link TypeHierarchy#isSubtype} does not compare them. Returns true if {@code castType} is
   * neither a declared type nor an array, or if {@code exprBound} is not of the same kind.
   *
   * @param exprBound the type of the casted expression, or a bound of it; its Java type is a
   *     subtype of that of {@code castType}, and it is not an array whose innermost component type
   *     is a type variable or an intersection
   * @param castType an annotated type that an expression is cast to
   * @param determinedByOtherBounds the type parameters of the class of {@code castType} that the
   *     invariant type arguments of other expression bounds determine; see {@link
   *     #invariantlyDeterminedByDowncasts}
   * @return true if the type arguments of the enclosing types within {@code exprBound} are
   *     compatible with those of {@code castType}
   */
  private boolean areUpcastEnclosingTypeArgumentsContained(
      AnnotatedTypeMirror exprBound,
      AnnotatedTypeMirror castType,
      Set<Element> determinedByOtherBounds) {
    if ((castType.getKind() != TypeKind.DECLARED && castType.getKind() != TypeKind.ARRAY)
        || exprBound.getKind() != castType.getKind()) {
      return true;
    }
    return areInnermostComponentTypeArgumentsContained(
        AnnotatedTypes.castedAsSuper(atypeFactory, exprBound, castType),
        castType,
        castType,
        determinedByOtherBounds,
        CovariantTypeArgumentComparison.COVARIANT);
  }

  /**
   * Returns true if the innermost component type of {@code arrayType} is a type variable or an
   * intersection.
   *
   * @param arrayType an array type
   * @return true if the innermost component type of {@code arrayType} is a type variable or an
   *     intersection
   */
  private static boolean hasTypeVariableOrIntersectionInnermostComponent(
      AnnotatedArrayType arrayType) {
    AnnotatedTypeMirror component = arrayType.getComponentType();
    while (component.getKind() == TypeKind.ARRAY) {
      component = ((AnnotatedArrayType) component).getComponentType();
    }
    return component.getKind() == TypeKind.TYPEVAR || component.getKind() == TypeKind.INTERSECTION;
  }

  /**
   * Returns the annotated analogue of {@link #uncheckedCastSources}: this method replaces a type
   * variable by its upper bound, an intersection by its bounds, and an array by arrays of the
   * results for its component type, which keep the primary qualifiers of the array. The bounds that
   * replace a type variable or an intersection get its primary qualifiers. For example, if {@code
   * type} is {@code T[]} where {@code T extends Runnable & Collection<@Nullable String>}, the
   * result is {@code Runnable[]} and {@code Collection<@Nullable String>[]}.
   *
   * @param type an annotated type
   * @return the types that {@code type} stands for, none of which is a type variable or an
   *     intersection or has one as its innermost component type
   */
  private List<AnnotatedTypeMirror> annotatedArrayCastSources(AnnotatedTypeMirror type) {
    switch (type.getKind()) {
      case TYPEVAR -> {
        // Java forbids cyclic type variable bounds, so this recursion terminates.
        return withPrimaryAnnotations(
            annotatedArrayCastSources(((AnnotatedTypeVariable) type).getUpperBound()),
            type.getPrimaryAnnotations());
      }
      case INTERSECTION -> {
        List<AnnotatedTypeMirror> result = new ArrayList<>();
        for (AnnotatedTypeMirror bound : ((AnnotatedIntersectionType) type).getBounds()) {
          result.addAll(annotatedArrayCastSources(bound));
        }
        // The qualifiers of the intersection, such as the use-site qualifiers of a type variable
        // whose upper bound it is, apply to each bound.
        return withPrimaryAnnotations(result, type.getPrimaryAnnotations());
      }
      case ARRAY -> {
        AnnotatedArrayType arrayType = (AnnotatedArrayType) type;
        List<AnnotatedTypeMirror> result = new ArrayList<>();
        for (AnnotatedTypeMirror component :
            annotatedArrayCastSources(arrayType.getComponentType())) {
          AnnotatedArrayType newArrayType =
              (AnnotatedArrayType)
                  AnnotatedTypeMirror.createType(
                      types.getArrayType(component.getUnderlyingType()), atypeFactory, false);
          newArrayType.addAnnotations(arrayType.getPrimaryAnnotations());
          newArrayType.setComponentType(component);
          result.add(newArrayType);
        }
        return result;
      }
      default -> {
        return Collections.singletonList(type);
      }
    }
  }

  /**
   * Returns true if a cast between types whose Java types are unrelated by subtyping (a sidecast,
   * as in a cast between two unrelated interfaces) is safe with respect to the qualifiers on type
   * arguments. A value of both types is an instance of each generic supertype G that the two types
   * have in common, and Java requires each class to have just one parameterization of G. So the
   * cast is safe if, for each such G, {@code exprType} viewed as an instance of G is a subtype of
   * {@code castType} viewed as an instance of G, ignoring primary qualifiers.
   *
   * <p>For example, if interfaces {@code A<T>} and {@code B<T>} both extend {@code Iterable<T>},
   * then a cast from {@code A<@Nullable String>} to {@code B<@NonNull String>} is unsafe, because
   * {@code Iterable<@Nullable String>} is not a subtype of {@code Iterable<@NonNull String>}.
   *
   * <p>If the Java types of the two views as instances of G differ, then the cast is unsafe unless
   * it is an unchecked cast (which {@link #isCastSafeIncludingElementTypes} handles), or unless
   * replacing the wildcard type arguments of the view of {@code exprType} by their upper bounds
   * soundly yields the Java type of the view of {@code castType}; see {@link
   * #withTypeArgumentUpperBounds}.
   *
   * <p>If both types are arrays, the cast is safe if the primary qualifiers of the component types
   * are compatible and {@link #isCastSafeIncludingElementTypes} holds for the component types. The
   * primary qualifiers must be the same if array components are invariant (see {@link
   * TypeHierarchy#hasInvariantArrayComponents}), and must satisfy {@link
   * #areQualifierParametersCompatible} in each hierarchy in which the component type of {@code
   * castType} has a qualifier parameter.
   *
   * @param castType annotated type of the cast; not a type variable
   * @param exprType annotated type of the casted expression; not a type variable
   * @return true if the sidecast from {@code exprType} to {@code castType} is safe with respect to
   *     the qualifiers on type arguments
   */
  private boolean isSidecastSafeIncludingTypeArguments(
      AnnotatedTypeMirror castType, AnnotatedTypeMirror exprType) {
    if (castType.getKind() == TypeKind.ARRAY && exprType.getKind() == TypeKind.ARRAY) {
      // Each component of the array is a value of both component types, whose Java types are
      // also unrelated.  Compare the primary qualifiers of the components, which no caller
      // compares, and the cast of the components.
      AnnotatedTypeMirror castComponent = ((AnnotatedArrayType) castType).getComponentType();
      AnnotatedTypeMirror exprComponent = ((AnnotatedArrayType) exprType).getComponentType();
      if (!qualHierarchy.isSubtypeShallow(
          exprComponent.getAnnotations(),
          exprComponent.getUnderlyingType(),
          castComponent.getAnnotations(),
          castComponent.getUnderlyingType())) {
        return false;
      }
      if (typeHierarchy.hasInvariantArrayComponents()
          && !qualHierarchy.isSubtypeShallow(
              castComponent.getAnnotations(),
              castComponent.getUnderlyingType(),
              AnnotatedTypes.findEffectiveLowerBoundAnnotations(qualHierarchy, exprComponent),
              exprComponent.getUnderlyingType())) {
        // The cast would permit storing, in the array, a value that its components do not permit.
        return false;
      }
      for (AnnotationMirror top : atypeFactory.getQualifierParameterHierarchies(castComponent)) {
        if (!areQualifierParametersCompatible(castComponent, exprComponent, top)) {
          return false;
        }
      }
      return isCastSafeIncludingElementTypes(castComponent, exprComponent);
    }
    if (castType.getKind() != TypeKind.DECLARED || exprType.getKind() != TypeKind.DECLARED) {
      return true;
    }
    TypeMirror exprTM = exprType.getUnderlyingType();
    TypeMirror castTM = castType.getUnderlyingType();
    Set<Element> visited = new HashSet<>();
    ArrayDeque<AnnotatedDeclaredType> worklist = new ArrayDeque<>();
    worklist.add((AnnotatedDeclaredType) castType);
    while (!worklist.isEmpty()) {
      AnnotatedDeclaredType castSuper = worklist.remove();
      if (!visited.add(castSuper.getUnderlyingType().asElement())) {
        continue;
      }
      worklist.addAll(castSuper.directSupertypes());
      if (castSuper.getTypeArguments().isEmpty()
          || !TypesUtils.isErasedSubtype(exprTM, castSuper.getUnderlyingType(), types)) {
        continue;
      }
      AnnotatedDeclaredType exprSuper =
          AnnotatedTypes.castedAsSuper(atypeFactory, exprType, castSuper);
      if (!types.isSubtype(exprSuper.getUnderlyingType(), castSuper.getUnderlyingType())) {
        if (TypesUtils.isUncheckedCast(exprTM, castTM, atypeFactory.getProcessingEnv())
            || ((Type) exprSuper.getUnderlyingType()).isRaw()) {
          // The run-time check does not verify the type arguments of castSuper.
          // isCastSafeIncludingElementTypes handles an unchecked cast, and
          // uncheckedTypeArgumentsContainAllPermittedTypes handles the type arguments that a raw
          // exprSuper does not determine.
          continue;
        }
        // The Java type arguments differ, but Java accepts the cast without an unchecked warning,
        // as in a cast from A<? extends String> to a non-generic Fixed when both extend Iterable:
        // castType fixes the Java type arguments of castSuper, so the run-time check verifies them
        // but not their qualifiers.  Compare the upper bounds of the type arguments of exprSuper
        // instead, if that is sound; otherwise, conservatively treat the cast as unsafe.
        AnnotatedDeclaredType exprSuperWithUpperBounds =
            withTypeArgumentUpperBounds(exprSuper, castSuper);
        if (exprSuperWithUpperBounds == null) {
          return false;
        }
        exprSuper = exprSuperWithUpperBounds;
      }
      // Compare only the type arguments; the caller checks the primary qualifiers.
      // uncheckedTypeArgumentsContainAllPermittedTypes treats the type arguments of castType that
      // castSuper determines as checked, so areDeterminingTypeArgumentsContained compares the
      // type arguments of castSuper that determine them without covariance:  a covariant type
      // argument of castSuper does not make a type argument of castType covariant.  Compare the
      // other type arguments of castSuper, which castType fixes, according to their variance.
      // As in the check of a downcast, a covariant type argument of castSuper that the invariant
      // type arguments determine is the type argument of the value, so the covariant comparison
      // skips it; for `interface Both<T> extends View2<T, T>`, where only the first type parameter
      // of View2 is covariant, every Both that is a `CovariantFirstView2<@Nullable String,
      // @NonNull String>` is a `Both<@NonNull String>`.  areDeterminingTypeArgumentsContained
      // still compares it.  A covariant type argument that the declaration of the class of
      // castType fixes, as for `interface FixedNonNullView extends View<@NonNull String>`, is
      // compared:  the class of exprType might fix it differently.
      AnnotatedDeclaredType castSuperForComparison = castSuper;
      Set<Integer> determinedIndexes =
          determinedCovariantTypeArgumentIndexes(
              exprSuper, castSuper, castType, Collections.emptySet());
      if (!determinedIndexes.isEmpty()) {
        DeclaredType genericCastSuper = genericCastTypeAsSuper(castType, exprSuper);
        List<? extends TypeMirror> genericArgs =
            genericCastSuper == null
                ? Collections.emptyList()
                : genericCastSuper.getTypeArguments();
        Set<Integer> determinedVariableIndexes = new HashSet<>();
        for (int i : determinedIndexes) {
          if (i < genericArgs.size() && containsTypeVariable(genericArgs.get(i))) {
            determinedVariableIndexes.add(i);
          }
        }
        if (!determinedVariableIndexes.isEmpty()) {
          castSuperForComparison = castSuper.shallowCopy();
          replaceTypeArguments(exprSuper, castSuperForComparison, determinedVariableIndexes);
        }
      }
      if (!areTypeArgumentsContained(
              exprSuper,
              castSuperForComparison,
              null,
              Collections.emptySet(),
              CovariantTypeArgumentComparison.COVARIANT,
              new EnclosingTypeComparisonHistory())
          || !areDeterminingTypeArgumentsContained(
              (AnnotatedDeclaredType) castType,
              (AnnotatedDeclaredType) exprType,
              exprSuper,
              castSuper)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns a view of {@code exprSuper} whose Java type is that of {@code castSuper}, obtained by
   * replacing each type argument of {@code exprSuper} that is a wildcard or a captured type
   * variable by its upper bound, or null if that is not sound or the Java types still differ.
   *
   * <p>The type argument of the value lies below that upper bound. Replacing the type argument by
   * the upper bound is sound at a covariant position. At an invariant position, it is sound only if
   * the upper bound has no proper subtype that the declared lower bound of the type parameter
   * permits (see {@link #hasNoProperSubtype(AnnotatedTypeMirror, AnnotationMirrorSet)}), so that
   * the type argument of the value is the upper bound. For example, in a cast from {@code A<?
   * extends @Untainted String>} to a non-generic {@code Fixed} when both extend {@code Iterable},
   * the result is {@code Iterable<@Untainted String>}. But this method does not replace a type
   * argument {@code ? extends @Tainted String}, because the value's type argument might be
   * {@code @Untainted String}.
   *
   * @param exprSuper the type of the casted expression, viewed as an instance of the class of
   *     {@code castSuper}; its Java type is not a subtype of that of {@code castSuper}
   * @param castSuper a supertype of the type of the cast
   * @return {@code exprSuper} with the upper bounds of its wildcard and captured type arguments, or
   *     null if that replacement is not sound or does not yield the Java type of {@code castSuper}
   */
  private @Nullable AnnotatedDeclaredType withTypeArgumentUpperBounds(
      AnnotatedDeclaredType exprSuper, AnnotatedDeclaredType castSuper) {
    if (exprSuper.isUnderlyingTypeRaw() || castSuper.isUnderlyingTypeRaw()) {
      return null;
    }
    AnnotatedDeclaredType exprEnclosing = exprSuper.getEnclosingType();
    AnnotatedDeclaredType castEnclosing = castSuper.getEnclosingType();
    if ((exprEnclosing == null) != (castEnclosing == null)
        || (exprEnclosing != null
            && castEnclosing != null
            && !types.isSameType(
                exprEnclosing.getUnderlyingType(), castEnclosing.getUnderlyingType()))) {
      return null;
    }
    List<AnnotatedTypeMirror> exprArgs = exprSuper.getTypeArguments();
    List<AnnotatedTypeMirror> castArgs = castSuper.getTypeArguments();
    List<? extends TypeParameterElement> typeParameters =
        ((TypeElement) castSuper.getUnderlyingType().asElement()).getTypeParameters();
    if (exprArgs.size() != castArgs.size() || typeParameters.size() != castArgs.size()) {
      return null;
    }
    List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(castSuper);
    List<AnnotatedTypeMirror> newArgs = new ArrayList<>(exprArgs);
    for (int i = 0; i < exprArgs.size(); i++) {
      AnnotatedTypeMirror exprArg = exprArgs.get(i);
      AnnotatedTypeMirror castArg = castArgs.get(i);
      AnnotatedTypeMirror newArg;
      if (exprArg.getKind() == TypeKind.WILDCARD) {
        newArg = ((AnnotatedWildcardType) exprArg).getExtendsBound();
      } else if (TypesUtils.isCapturedTypeVariable(exprArg.getUnderlyingType())) {
        newArg = ((AnnotatedTypeVariable) exprArg).getUpperBound();
      } else {
        newArg = exprArg;
      }
      if (!types.isSameType(newArg.getUnderlyingType(), castArg.getUnderlyingType())) {
        return null;
      }
      if (newArg != exprArg) {
        if (!covariantIndexes.contains(i)
            && !hasNoProperSubtype(newArg, declaredLowerBoundAnnotations(typeParameters.get(i)))) {
          return null;
        }
        newArgs.set(i, newArg);
      }
    }
    // The copy of castSuper has the Java type of castSuper, which is now the Java type of the
    // result.
    AnnotatedDeclaredType result = castSuper.deepCopy();
    result.replaceAnnotations(exprSuper.getPrimaryAnnotations());
    result.setTypeArguments(newArgs);
    result.setEnclosingType(exprEnclosing);
    return result;
  }

  /**
   * Returns true if each covariant type argument of {@code castSuper}, and of each of its enclosing
   * types, that determines a type argument of {@code castType} is contained by the corresponding
   * type argument of {@code exprSuper}, as is each invariant one that is only an upper bound (see
   * below). A type argument of {@code castSuper} determines a type argument of {@code castType} if,
   * in the generic class of {@code castType} viewed as an instance of the class of {@code
   * castSuper}, it contains an occurrence of a type parameter that preserves the qualifiers of its
   * type argument; see {@link #containsQualifierPreservingOccurrence}.
   *
   * <p>For example, suppose that {@code View<T>} is covariant in {@code T}. If {@code B<T>} extends
   * {@code View<T>}, then the type argument of {@code View<T>} determines that of {@code B}, so a
   * covariant type argument does not make the cast safe: a value of type {@code A<@NonNull String>}
   * is not necessarily a {@code B<@Nullable String>}, because {@code B} might have a method {@code
   * set(T)}. If the non-generic {@code Fixed} extends {@code View<@Nullable String>}, then the type
   * argument of {@code View<@Nullable String>} determines no type argument, so the caller compares
   * it covariantly.
   *
   * <p>This method compares a determining type argument of {@code exprSuper} invariantly (see
   * {@link #isContainedInvariantly}) if the class of {@code exprType} fixes it, as for {@code A<T>}
   * that extends {@code View<T>}, where {@code A} is not covariant. But if a covariant type
   * parameter of the class of {@code exprType} occurs in it, as for {@code @Covariant(0) C<T>} that
   * extends {@code View<T>}, then it is only an upper bound on the type argument of the value, so
   * the type argument of {@code castSuper} must contain every subtype of it (see {@link
   * #containsEverySubtype}): a value of type {@code C<@Nullable String>} can be a {@code C<@NonNull
   * String>} and a {@code B<@NonNull String>}. That holds even for an invariant type argument of
   * {@code castSuper}, which the caller compares invariantly: if {@code C} and {@code B} extend an
   * invariant {@code Shared<T>}, a value of type {@code C<@Nullable String>} can still be a {@code
   * B<@NonNull String>}. As in the check of a downcast, the declared lower bound of the type
   * parameter of the class of {@code castType} limits the subtypes.
   *
   * <p>As in the check of a downcast, a type parameter of the class of {@code castType} that is
   * declared {@link org.checkerframework.framework.qual.Covariant} can be widened, and one that a
   * position that the class of {@code exprType} fixes determines (see {@link
   * #collectDeterminedTypeVariables}) does not vary. So a covariant type argument of {@code
   * castSuper} that the class of {@code exprType} fixes and that mentions only covariant type
   * parameters of the class of {@code castType}, as for {@code @Covariant(0) interface ReadView<T>
   * extends View<T>}, is compared covariantly, as the caller does. For example, a value of type
   * {@code A<@NonNull String>} that is a {@code ReadView} is a {@code ReadView<@Nullable String>}.
   * Likewise, {@link #containsEverySubtype} compares a type argument of {@code exprSuper} that is
   * only an upper bound with those type parameters in mind: for {@code interface Both<T> extends
   * View2<T, T>}, if the class of {@code exprType} fixes the invariant second type argument of
   * {@code View2}, then it determines {@code T}.
   *
   * @param castType an annotated type that an expression is cast to
   * @param exprType the annotated type of the expression
   * @param exprSuper {@code exprType} viewed as an instance of the class of {@code castSuper}
   * @param castSuper a supertype of {@code castType}
   * @return true if each covariant type argument of {@code castSuper} that determines a type
   *     argument of {@code castType} contains that of {@code exprSuper}
   */
  private boolean areDeterminingTypeArgumentsContained(
      AnnotatedDeclaredType castType,
      AnnotatedDeclaredType exprType,
      AnnotatedDeclaredType exprSuper,
      AnnotatedDeclaredType castSuper) {
    // The generic class of castType, with the declared bounds of its type parameters.
    AnnotatedDeclaredType genericCastType =
        atypeFactory.getAnnotatedType((TypeElement) castType.getUnderlyingType().asElement());
    // The type parameters of the generic class of castType and of its enclosing types, and the
    // corresponding type arguments of castType.
    List<AnnotatedTypeVariable> typeParameters = new ArrayList<>();
    List<AnnotatedTypeMirror> castTypeArgs = new ArrayList<>();
    for (AnnotatedDeclaredType genericLevel = genericCastType, castLevel = castType;
        genericLevel != null && castLevel != null;
        genericLevel = genericLevel.getEnclosingType(), castLevel = castLevel.getEnclosingType()) {
      List<AnnotatedTypeMirror> levelTypeParameters = genericLevel.getTypeArguments();
      List<AnnotatedTypeMirror> levelTypeArgs = castLevel.getTypeArguments();
      if (levelTypeParameters.size() != levelTypeArgs.size()) {
        // castLevel is raw.
        continue;
      }
      for (int i = 0; i < levelTypeParameters.size(); i++) {
        typeParameters.add((AnnotatedTypeVariable) levelTypeParameters.get(i));
        castTypeArgs.add(levelTypeArgs.get(i));
      }
    }
    if (typeParameters.isEmpty()) {
      return true;
    }
    AnnotatedDeclaredType castSuperElementType =
        atypeFactory.getAnnotatedType((TypeElement) castSuper.getUnderlyingType().asElement());
    // The generic class of castType viewed as an instance of the class of castSuper.
    AnnotatedDeclaredType genericSuper =
        AnnotatedTypes.asSuper(atypeFactory, genericCastType, castSuperElementType);
    // The generic class of exprType, and its view as an instance of the class of castSuper.
    AnnotatedDeclaredType genericExprType =
        atypeFactory.getAnnotatedType((TypeElement) exprType.getUnderlyingType().asElement());
    AnnotatedDeclaredType genericExprSuper =
        AnnotatedTypes.asSuper(atypeFactory, genericExprType, castSuperElementType);
    // The covariant type parameters of the generic class of exprType and of its enclosing types.
    List<TypeMirror> covariantExprTypeParameters = new ArrayList<>();
    for (AnnotatedDeclaredType level = genericExprType;
        level != null;
        level = level.getEnclosingType()) {
      List<AnnotatedTypeMirror> levelTypeParameters = level.getTypeArguments();
      for (int i : typeHierarchy.getCovariantArgIndexes(level)) {
        if (0 <= i && i < levelTypeParameters.size()) {
          covariantExprTypeParameters.add(levelTypeParameters.get(i).getUnderlyingType());
        }
      }
    }
    // The covariant type parameters of the class of castType and of its enclosing classes.
    List<TypeParameterElement> covariantCastTypeParameters = covariantTypeParameters(castType);
    Map<Element, AnnotatedTypeVariable> typeParameterDeclarations =
        castTypeParameterDeclarations(castType);
    // The type parameters of the class of castType that a type argument of castSuper determines
    // (see collectDeterminedTypeVariables) where the class of exprType fixes the type argument of
    // exprSuper, which the caller compared with it.  For example, if `@Covariant(0) interface
    // C<A, B> extends View2<A, B>` and `interface Both<T> extends View2<T, T>`, the second type
    // argument determines T in a cast from C to Both.
    Set<Element> determinedCastTypeParameters = new HashSet<>();
    // The type parameters of the class of castType that the caller compared by containment where
    // the class of exprType fixes the type argument of exprSuper.
    Set<Element> comparedByContainment = new HashSet<>();
    // The type arguments of exprSuper that are only upper bounds and that determine a type
    // argument of castType, with the corresponding type arguments of castSuper and genericSuper.
    // They are compared after determinedCastTypeParameters is complete.
    List<AnnotatedTypeMirror> upperBoundExprArgs = new ArrayList<>();
    List<AnnotatedTypeMirror> upperBoundCastArgs = new ArrayList<>();
    List<AnnotatedTypeMirror> upperBoundGenericArgs = new ArrayList<>();
    for (AnnotatedDeclaredType exprLevel = exprSuper,
            castLevel = castSuper,
            genericLevel = genericSuper,
            genericExprLevel = genericExprSuper;
        exprLevel != null && castLevel != null && genericLevel != null;
        exprLevel = exprLevel.getEnclosingType(), castLevel = castLevel.getEnclosingType(),
            genericLevel = genericLevel.getEnclosingType(),
            genericExprLevel =
                genericExprLevel == null ? null : genericExprLevel.getEnclosingType()) {
      if (exprLevel.isUnderlyingTypeRaw()
          || castLevel.isUnderlyingTypeRaw()
          || genericLevel.isUnderlyingTypeRaw()) {
        continue;
      }
      List<AnnotatedTypeMirror> exprArgs = exprLevel.getTypeArguments();
      List<AnnotatedTypeMirror> castArgs = castLevel.getTypeArguments();
      List<AnnotatedTypeMirror> genericArgs = genericLevel.getTypeArguments();
      if (exprArgs.size() != castArgs.size() || genericArgs.size() != castArgs.size()) {
        continue;
      }
      List<AnnotatedTypeMirror> genericExprArgs =
          genericExprLevel == null || genericExprLevel.isUnderlyingTypeRaw()
              ? null
              : genericExprLevel.getTypeArguments();
      List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(castLevel);
      for (int i = 0; i < castArgs.size(); i++) {
        AnnotatedTypeMirror genericArg = genericArgs.get(i);
        // If the generic class of exprType cannot be viewed as an instance of the class of
        // castSuper, conservatively treat the type argument of exprSuper as an upper bound.
        int index = i;
        boolean isUpperBound =
            genericExprArgs == null
                || genericExprArgs.size() != castArgs.size()
                || covariantExprTypeParameters.stream()
                    .anyMatch(tp ->
                        ((Type) genericExprArgs.get(index).getUnderlyingType())
                            .contains((Type) tp));
        if (!isUpperBound) {
          collectDeterminedTypeVariables(
              genericArg,
              !covariantIndexes.contains(i),
              typeParameterDeclarations,
              determinedCastTypeParameters);
          if (covariantIndexes.contains(i)) {
            collectContainmentComparedTypeVariables(
                genericArg, true, typeParameterDeclarations, comparedByContainment);
          } else if (genericArg.getKind() == TypeKind.TYPEVAR) {
            // The caller compared the invariant type argument itself by containment.
            collectDeterminedTypeVariables(
                genericArg, true, typeParameterDeclarations, comparedByContainment);
          }
        }
        // TypeHierarchy#isSubtype compares an invariant type argument that is not a wildcard by
        // structural equality.
        boolean byStructuralEquality =
            genericArg.getKind() != TypeKind.WILDCARD && !covariantIndexes.contains(i);
        boolean determinesTypeArgument = false;
        // True if some type parameter occurs only within a type argument of Class that structural
        // equality compares but subtyping ignores, as T in `Shared<Class<T>>`.
        boolean determinesOnlyWithinClass = false;
        // True if some type parameter occurs only within a type argument of Class, including one
        // that structural equality compares because it is nested within an invariant type argument,
        // as T in `View<Pair<Class<T>, String>>`, where View is covariant and Pair is not.
        boolean occursOnlyWithinClass = false;
        for (int j = 0; j < typeParameters.size(); j++) {
          AnnotatedTypeVariable typeParameter = typeParameters.get(j);
          AnnotatedTypeMirror castTypeArg = castTypeArgs.get(j);
          if (containsQualifierPreservingOccurrence(
              genericArg, typeParameter, castTypeArg, byStructuralEquality)) {
            determinesTypeArgument = true;
            if (byStructuralEquality
                && !containsQualifierPreservingOccurrence(
                    genericArg, typeParameter, castTypeArg, false)) {
              determinesOnlyWithinClass = true;
            }
            if (!containsQualifierPreservingOccurrence(
                genericArg, typeParameter, castTypeArg, byStructuralEquality, false)) {
              occursOnlyWithinClass = true;
            }
          }
        }
        if (!determinesTypeArgument) {
          continue;
        }
        if (isUpperBound && determinesOnlyWithinClass) {
          // The type argument of Class in the value can differ from that in exprSuper, as for a
          // value of type `C<@Nullable String>` that is a `C<@NonNull String>`, where
          // `@Covariant(0) interface C<T> extends Shared<Class<T>>`.  containsEverySubtype ignores
          // the type arguments of Class, but uncheckedTypeArgumentsContainAllPermittedTypes treats
          // the type argument of castType as checked.
          return false;
        }
        if (isUpperBound
            && genericExprArgs != null
            && genericExprArgs.size() == castArgs.size()
            && hasNonWideningOccurrence(
                genericExprArgs.get(index),
                covariantExprTypeParameters,
                occursOnlyWithinClass,
                Collections.newSetFromMap(new IdentityHashMap<>()))) {
          // A covariant type parameter of the class of exprType occurs at a position of the type
          // argument of exprSuper that is not widening, such as within the invariant type argument
          // of List in `@Covariant(0) interface A<T> extends View<List<T>>`.  The value's type
          // argument at that position can differ from that of exprSuper, as for a value of type
          // `A<@Nullable String>` that is an `A<@NonNull String>`, so no comparison with exprSuper
          // shows that the value has the type argument of castSuper.  The qualifiers of the type
          // arguments of Class do not matter, so an occurrence within one counts only if a type
          // argument of castType is compared only there.
          return false;
        }
        if (!isUpperBound
            && (!covariantIndexes.contains(i)
                || isWidenedByCovariantCastTypeParameters(
                    genericLevel.getUnderlyingType(), i, covariantCastTypeParameters))) {
          // The class of exprType fixes the type argument, and the caller compared it invariantly
          // if it is invariant.  If it is covariant and mentions only covariant type parameters of
          // the class of castType, at widening positions, then the caller's covariant comparison
          // suffices:  the value can be widened to castType, as a value of type `A<@NonNull
          // String>` that is a `ReadView` is a `ReadView<@Nullable String>`, for `@Covariant(0)
          // interface ReadView<T> extends View<T>`.
          continue;
        }
        if (!isUpperBound) {
          // isContainedInvariantly does not compare the type arguments of enclosing types within
          // the type arguments, and the caller compared them covariantly, as for the type
          // argument of CovariantOuter<T> in `View<CovariantOuter<T>.Inner>`.
          if (!isContainedInvariantly(exprArgs.get(i), castArgs.get(i))
              || !areNestedEnclosingTypeArgumentsCompatible(
                  exprArgs.get(i), castArgs.get(i), false, new EnclosingTypeComparisonHistory())) {
            return false;
          }
          continue;
        }
        upperBoundExprArgs.add(exprArgs.get(i));
        upperBoundCastArgs.add(castArgs.get(i));
        upperBoundGenericArgs.add(genericArg);
      }
    }
    // As in the check of a downcast, structural equality does not compare every type argument
    // completely.
    removeIncompletelyComparedTypeParameters(
        determinedCastTypeParameters, castType, comparedByContainment);
    DeclarationFixedPartsContext fixedPartsContext =
        new DeclarationFixedPartsContext(determinedCastTypeParameters, typeParameterDeclarations);
    for (int i = 0; i < upperBoundExprArgs.size(); i++) {
      AnnotatedTypeMirror genericArg = upperBoundGenericArgs.get(i);
      // containsEverySubtype does not compare the type arguments of enclosing types within the type
      // arguments, and the caller compared them covariantly and ignored the lower bound of a
      // wildcard.  As in areTypeArgumentsContained, compare them, except where the type argument is
      // that of the value or can be widened, for which the caller's comparison suffices.  For
      // example, a value of type `C<Outer<@Tainted String>.Inner>` is not necessarily a `B<? super
      // Outer<@Untainted String>.Inner>`.
      if (!areTypeVariablesDetermined(genericArg.getUnderlyingType(), determinedCastTypeParameters)
          && !mentionsOnlyWideningCovariantCastTypeParameters(
              genericArg.getUnderlyingType(), covariantCastTypeParameters)
          && !areNestedEnclosingTypeArgumentsCompatible(
              withDeclarationFixedParts(
                  upperBoundExprArgs.get(i),
                  upperBoundCastArgs.get(i),
                  genericArg.getUnderlyingType(),
                  genericArg,
                  fixedPartsContext),
              upperBoundCastArgs.get(i),
              false,
              new EnclosingTypeComparisonHistory())) {
        return false;
      }
      // Passing the generic type argument applies the declared lower bound of the type parameter
      // of the class of castType, as the check of a downcast does.
      if (!containsEverySubtype(
          upperBoundExprArgs.get(i),
          upperBoundCastArgs.get(i),
          genericArg.getUnderlyingType(),
          covariantCastTypeParameters,
          determinedCastTypeParameters,
          AnnotationMirrorSet.emptySet())) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if one of {@code typeVariables} occurs within {@code type} at a position that is
   * not widening: within an invariant type argument that is not a wildcard, as {@code T} does in
   * {@code List<T>}, within the lower bound of a wildcard, or within an array component if array
   * components are invariant (see {@link TypeHierarchy#hasInvariantArrayComponents}). An occurrence
   * at the top level of {@code type}, within a covariant type argument or a covariant array
   * component, or within the upper bound of a wildcard is widening, unless it is also within such a
   * non-widening position. As {@link TypeHierarchy#isSubtype} does, this method ignores the type
   * arguments of {@code java.lang.Class}, and the type arguments of a raw type, which are unknown.
   * However, if {@code searchClassWithinInvariant} is true, it does not ignore a type argument of
   * {@code java.lang.Class} that is within a non-widening position, as {@code T} is in {@code
   * Pair<Class<T>, String>}, where {@code Pair} is invariant.
   *
   * <p>If a type variable varies covariantly, then at a widening position the corresponding part of
   * a type varies covariantly too, but at another position it varies arbitrarily.
   *
   * @param type an annotated type, such as a type argument of a supertype of a generic class
   * @param typeVariables type variables
   * @param searchClassWithinInvariant true if an occurrence within a type argument of {@code
   *     java.lang.Class} counts if it is within a position that is not widening
   * @param visited the types that have been examined or are being examined, compared by reference
   *     equality; a type can be cyclic
   * @return true if one of {@code typeVariables} occurs within {@code type} at a position that is
   *     not widening
   */
  private boolean hasNonWideningOccurrence(
      AnnotatedTypeMirror type,
      List<TypeMirror> typeVariables,
      boolean searchClassWithinInvariant,
      Set<AnnotatedTypeMirror> visited) {
    if (!visited.add(type)) {
      return false;
    }
    switch (type.getKind()) {
      case ARRAY -> {
        AnnotatedTypeMirror componentType = ((AnnotatedArrayType) type).getComponentType();
        // An invariant array component is not a widening position.
        return typeHierarchy.hasInvariantArrayComponents()
            ? mentionsAny(
                componentType.getUnderlyingType(), typeVariables, searchClassWithinInvariant)
            : hasNonWideningOccurrence(
                componentType, typeVariables, searchClassWithinInvariant, visited);
      }
      case WILDCARD -> {
        AnnotatedWildcardType wildcard = (AnnotatedWildcardType) type;
        TypeMirror superBound = wildcard.getUnderlyingType().getSuperBound();
        return mentionsAny(superBound, typeVariables, searchClassWithinInvariant)
            || hasNonWideningOccurrence(
                wildcard.getExtendsBound(), typeVariables, searchClassWithinInvariant, visited);
      }
      case DECLARED -> {
        AnnotatedDeclaredType declaredType = (AnnotatedDeclaredType) type;
        if (TypesUtils.isClass(declaredType.getUnderlyingType())) {
          return false;
        }
        AnnotatedDeclaredType enclosingType = declaredType.getEnclosingType();
        if (enclosingType != null
            && hasNonWideningOccurrence(
                enclosingType, typeVariables, searchClassWithinInvariant, visited)) {
          return true;
        }
        if (declaredType.isUnderlyingTypeRaw()) {
          return false;
        }
        List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(declaredType);
        List<AnnotatedTypeMirror> typeArgs = declaredType.getTypeArguments();
        for (int i = 0; i < typeArgs.size(); i++) {
          AnnotatedTypeMirror typeArg = typeArgs.get(i);
          if (covariantIndexes.contains(i) || typeArg.getKind() == TypeKind.WILDCARD) {
            if (hasNonWideningOccurrence(
                typeArg, typeVariables, searchClassWithinInvariant, visited)) {
              return true;
            }
          } else if (mentionsAny(
              typeArg.getUnderlyingType(), typeVariables, searchClassWithinInvariant)) {
            return true;
          }
        }
        return false;
      }
      default -> {
        return false;
      }
    }
  }

  /**
   * Returns true if {@code type} mentions one of {@code typeVariables}.
   *
   * @param type a Java type, or null
   * @param typeVariables type variables
   * @param searchClass true if a mention within a type argument of {@code java.lang.Class} counts
   * @return true if {@code type} is non-null and mentions one of {@code typeVariables}
   */
  private static boolean mentionsAny(
      @Nullable TypeMirror type, List<TypeMirror> typeVariables, boolean searchClass) {
    if (type == null) {
      return false;
    }
    switch (type.getKind()) {
      case WILDCARD -> {
        WildcardType wildcard = (WildcardType) type;
        return mentionsAny(wildcard.getExtendsBound(), typeVariables, searchClass)
            || mentionsAny(wildcard.getSuperBound(), typeVariables, searchClass);
      }
      case ARRAY -> {
        return mentionsAny(((ArrayType) type).getComponentType(), typeVariables, searchClass);
      }
      case DECLARED -> {
        DeclaredType declaredType = (DeclaredType) type;
        if (!searchClass && TypesUtils.isClass(declaredType)) {
          return false;
        }
        if (mentionsAny(declaredType.getEnclosingType(), typeVariables, searchClass)) {
          return true;
        }
        for (TypeMirror typeArg : declaredType.getTypeArguments()) {
          if (mentionsAny(typeArg, typeVariables, searchClass)) {
            return true;
          }
        }
        return false;
      }
      default -> {
        for (TypeMirror typeVariable : typeVariables) {
          if (((Type) type).contains((Type) typeVariable)) {
            return true;
          }
        }
        return false;
      }
    }
  }

  /**
   * Returns copies of {@code types} whose primary annotations are replaced by {@code annos}, in
   * each hierarchy that {@code annos} has an annotation in. For example, if {@code T extends
   * Runnable & @NonNull Collection<@NonNull String>}, the sources of {@code @Nullable T} are
   * {@code @Nullable Runnable} and {@code @Nullable Collection<@NonNull String>}.
   *
   * @param types the types to copy; none is a type variable or an intersection
   * @param annos the annotations to apply to each of {@code types}
   * @return copies of {@code types} with the primary annotations {@code annos}, or {@code types}
   *     itself if {@code annos} is empty
   */
  private static List<AnnotatedTypeMirror> withPrimaryAnnotations(
      List<AnnotatedTypeMirror> types, AnnotationMirrorSet annos) {
    if (annos.isEmpty()) {
      return types;
    }
    List<AnnotatedTypeMirror> result = new ArrayList<>(types.size());
    for (AnnotatedTypeMirror type : types) {
      AnnotatedTypeMirror copy = type.shallowCopy();
      copy.replaceAnnotations(annos);
      result.add(copy);
    }
    return result;
  }

  /**
   * Returns the types from which a cast is checked or unchecked in place of a cast from {@code
   * exprTM}: a cast from {@code exprTM} is unchecked if a cast from each of them is unchecked. The
   * result contains each bound of {@code exprTM} if it is an intersection, and otherwise {@code
   * exprTM} itself, except that this method replaces a type variable by its upper bound and an
   * array by arrays of the results for its component type. For example, if {@code exprTM} is {@code
   * T[]} where {@code T extends Collection<String> & Serializable}, the result is {@code
   * Collection<String>[]} and {@code Serializable[]}.
   *
   * <p>javac reports an unchecked cast from such a {@code T[]} to {@code ArrayList<String>[]}, but
   * the cast from {@code Collection<String>[]} to {@code ArrayList<String>[]} is checked.
   *
   * @param exprTM the Java type of a casted expression
   * @return the types from which a cast is checked or unchecked in place of a cast from {@code
   *     exprTM}
   */
  private List<TypeMirror> uncheckedCastSources(TypeMirror exprTM) {
    switch (exprTM.getKind()) {
      case TYPEVAR -> {
        return uncheckedCastSources(((TypeVariable) exprTM).getUpperBound());
      }
      case INTERSECTION -> {
        List<TypeMirror> result = new ArrayList<>();
        for (TypeMirror bound : ((IntersectionType) exprTM).getBounds()) {
          result.addAll(uncheckedCastSources(bound));
        }
        return result;
      }
      case ARRAY -> {
        List<TypeMirror> result = new ArrayList<>();
        for (TypeMirror component : uncheckedCastSources(((ArrayType) exprTM).getComponentType())) {
          result.add(types.getArrayType(component));
        }
        return result;
      }
      default -> {
        return Collections.singletonList(exprTM);
      }
    }
  }

  /**
   * Returns true if {@link #areTypeArgumentsContained} holds for the innermost component types of
   * {@code exprSuper} and {@code castSuper}, which this method obtains by removing array levels
   * from both while both are arrays. If both innermost component types are uses of the same type
   * variable, this method compares their upper bounds instead; if that upper bound is an
   * intersection, this method compares each of its bounds that is a supertype of the innermost
   * component type of {@code castType}. If that upper bound is an array, as for a captured type
   * variable, this method also compares the qualifiers of its components. Otherwise, returns true
   * if the innermost component types are not both declared types.
   *
   * <p>This method removes every array level from {@code castType}, which can have more array
   * levels than {@code castSuper}. For example, in a cast from {@code Object[]} to {@code
   * View<@Nullable String>[][]}, {@code castSuper} is {@code Object[]}, so this method compares
   * {@code Object} with {@code Object}, and the innermost component type of {@code castType} is
   * {@code View<@Nullable String>}.
   *
   * @param exprSuper the type of the casted expression, viewed as an instance of the class of
   *     {@code castSuper}
   * @param castSuper a supertype of the type of the cast, or that type itself
   * @param castType the type of a cast
   * @param determinedByOtherBounds the type parameters of the class of the innermost component type
   *     of {@code castType} that the invariant type arguments of other expression bounds determine;
   *     see {@link #invariantlyDeterminedByDowncasts}
   * @param covariantComparison how this method compares a covariant type argument
   * @return true if the type arguments of the innermost component types are contained
   */
  private boolean areInnermostComponentTypeArgumentsContained(
      AnnotatedTypeMirror exprSuper,
      AnnotatedTypeMirror castSuper,
      AnnotatedTypeMirror castType,
      Set<Element> determinedByOtherBounds,
      CovariantTypeArgumentComparison covariantComparison) {
    while (exprSuper.getKind() == TypeKind.ARRAY && castSuper.getKind() == TypeKind.ARRAY) {
      exprSuper = ((AnnotatedArrayType) exprSuper).getComponentType();
      castSuper = ((AnnotatedArrayType) castSuper).getComponentType();
    }
    while (castType.getKind() == TypeKind.ARRAY) {
      castType = ((AnnotatedArrayType) castType).getComponentType();
    }
    // If the component types are type variables, then castSuper might be a copy of the type
    // variable of exprSuper whose upper bound is the cast's component type viewed as an instance of
    // that upper bound, as for a cast from T[] to ArrayList<@NonNull String>[] where T extends
    // Collection<@Nullable String>.  TypeHierarchy#isSubtype compares only the primary qualifiers
    // of two uses of the same type variable, so compare the upper bounds.  Java forbids cyclic
    // type variable bounds, so this loop terminates.
    while (exprSuper.getKind() == TypeKind.TYPEVAR
        && castSuper.getKind() == TypeKind.TYPEVAR
        && types.isSameType(exprSuper.getUnderlyingType(), castSuper.getUnderlyingType())) {
      exprSuper = ((AnnotatedTypeVariable) exprSuper).getUpperBound();
      castSuper = ((AnnotatedTypeVariable) castSuper).getUpperBound();
    }
    if (exprSuper.getKind() == TypeKind.ARRAY && castSuper.getKind() == TypeKind.ARRAY) {
      // The upper bound of a captured type variable is an array, as for a cast from C[] to
      // Integer[][] where C is the capture of `? extends @Nullable Number[]`.  The caller's use of
      // TypeHierarchy#isSubtype compared only the primary qualifiers of the type variables, so
      // compare the component qualifiers of the bounds here.
      AnnotatedTypeMirror castSuperCopy = castSuper.shallowCopy();
      castSuperCopy.replaceAnnotations(exprSuper.getPrimaryAnnotations());
      return isSubtypeWithFixedTypeArguments(
              exprSuper,
              withDeterminedCovariantTypeArgumentsOf(
                  exprSuper, castSuperCopy, castType, determinedByOtherBounds))
          && areInnermostComponentTypeArgumentsContained(
              exprSuper, castSuper, castType, determinedByOtherBounds, covariantComparison);
    }
    if (exprSuper.getKind() == TypeKind.INTERSECTION) {
      // The type variable has an intersection upper bound, as for a cast from T[] to
      // ArrayList<@NonNull String>[] where T extends Collection<@Nullable String> & Serializable.
      // Compare each bound that is a supertype of the cast's component type with that component
      // type viewed as an instance of the bound.
      if (castType.getKind() != TypeKind.DECLARED) {
        return true;
      }
      EnclosingTypeComparisonHistory history = new EnclosingTypeComparisonHistory();
      List<AnnotatedDeclaredType> comparedBounds = new ArrayList<>();
      for (AnnotatedTypeMirror bound : ((AnnotatedIntersectionType) exprSuper).getBounds()) {
        if (bound.getKind() == TypeKind.DECLARED
            && TypesUtils.isErasedSubtype(
                castType.getUnderlyingType(), bound.getUnderlyingType(), types)) {
          comparedBounds.add((AnnotatedDeclaredType) bound);
        }
      }
      // This method returns false unless every bound in comparedBounds passes its invariant
      // comparisons, so a type parameter that one of them determines is determined in the
      // comparison of each of them.
      Set<Element> determinedByBounds = new HashSet<>(determinedByOtherBounds);
      if (comparedBounds.size() > 1) {
        for (AnnotatedDeclaredType bound : comparedBounds) {
          determinedByBounds.addAll(invariantlyDeterminedCastTypeParameters(castType, bound));
        }
      }
      for (AnnotatedDeclaredType bound : comparedBounds) {
        AnnotatedDeclaredType castTypeAsBound =
            AnnotatedTypes.castedAsSuper(atypeFactory, castType, bound);
        if (!areTypeArgumentsContained(
            bound, castTypeAsBound, castType, determinedByBounds, covariantComparison, history)) {
          return false;
        }
      }
      return true;
    }
    if (exprSuper.getKind() != TypeKind.DECLARED || castSuper.getKind() != TypeKind.DECLARED) {
      return true;
    }
    return areTypeArgumentsContained(
        (AnnotatedDeclaredType) exprSuper,
        (AnnotatedDeclaredType) castSuper,
        castType,
        determinedByOtherBounds,
        covariantComparison,
        new EnclosingTypeComparisonHistory());
  }

  /**
   * Returns the type parameters of the class of {@code castType}, and of the classes of its
   * enclosing types, that are declared {@link org.checkerframework.framework.qual.Covariant}.
   *
   * <p>{@link #areTypeArgumentsContained} compares a covariant type argument of an enclosing type
   * covariantly, so a covariant type parameter of an enclosing class can be widened as one of the
   * class of the cast can. For example, if {@code Outer<T>} is declared {@code @Covariant(0)} and
   * declares {@code class Parent} and {@code class Child extends Parent}, then a value of type
   * {@code Outer<@NonNull String>.Parent} that is a {@code Child} is an {@code Outer<@Nullable
   * String>.Child}.
   *
   * @param castType the innermost component type of the type of a cast
   * @return the covariant type parameters of the class of {@code castType} and of the classes of
   *     its enclosing types, or an empty list if {@code castType} is not a declared type
   */
  private List<TypeParameterElement> covariantTypeParameters(AnnotatedTypeMirror castType) {
    if (castType.getKind() != TypeKind.DECLARED) {
      return Collections.emptyList();
    }
    List<TypeParameterElement> result = new ArrayList<>();
    for (AnnotatedDeclaredType level = (AnnotatedDeclaredType) castType;
        level != null;
        level = level.getEnclosingType()) {
      List<? extends TypeParameterElement> typeParameters =
          ((TypeElement) level.getUnderlyingType().asElement()).getTypeParameters();
      for (int i : typeHierarchy.getCovariantArgIndexes(level)) {
        if (0 <= i && i < typeParameters.size()) {
          result.add(typeParameters.get(i));
        }
      }
    }
    return result;
  }

  /**
   * Returns the supertype of the generic class of {@code castType} whose class is that of {@code
   * exprSuper}. For example, if {@code castType} is {@code ArrayList<String>} and {@code exprSuper}
   * is {@code Collection<String>}, the result is {@code Collection<E>}.
   *
   * @param castType the innermost component type of the type of a cast
   * @param exprSuper the innermost component type of the casted expression, viewed as an instance
   *     of a supertype of the class of {@code castType}
   * @return the supertype of the generic class of {@code castType} whose class is that of {@code
   *     exprSuper}, or null if there is none
   */
  private @Nullable DeclaredType genericCastTypeAsSuper(
      AnnotatedTypeMirror castType, AnnotatedTypeMirror exprSuper) {
    if (castType.getKind() != TypeKind.DECLARED) {
      return null;
    }
    TypeMirror genericCastType =
        ((AnnotatedDeclaredType) castType).getUnderlyingType().asElement().asType();
    TypeMirror result =
        TypesUtils.asSuper(
            genericCastType,
            types.erasure(exprSuper.getUnderlyingType()),
            atypeFactory.getProcessingEnv());
    return result != null && result.getKind() == TypeKind.DECLARED ? (DeclaredType) result : null;
  }

  /**
   * Returns true if the type argument of {@code genericCastSuper} at {@code index} mentions a type
   * variable, and every type variable that it mentions is a type parameter of the class of the cast
   * that is declared {@link org.checkerframework.framework.qual.Covariant} and occurs only at
   * widening positions (see {@link #mentionsOnlyWideningCovariantCastTypeParameters}). For example,
   * for {@code @Covariant(0) interface ReadView<T> extends View<T>}, the type argument of {@code
   * View<T>} is the covariant type parameter {@code T} of {@code ReadView}, and for
   * {@code @Covariant(0) interface ReadView<T> extends View<Outer<T>.Inner>}, the type argument of
   * {@code View<Outer<T>.Inner>} mentions only {@code T}.
   *
   * <p>A value of the class of the cast can then be widened to the cast type wherever the type
   * argument of the value is a subtype of the type argument of the cast, part by part. A part at
   * which the type argument is invariant is still compared invariantly.
   *
   * @param genericCastSuper the result of {@link #genericCastTypeAsSuper}, or null
   * @param index the index of a type argument of {@code genericCastSuper}
   * @param covariantCastTypeParameters the type parameters of the class of the cast that are
   *     declared {@link org.checkerframework.framework.qual.Covariant}
   * @return true if the type argument of {@code genericCastSuper} at {@code index} mentions only
   *     covariant type parameters of the class of the cast, at widening positions
   */
  private static boolean isWidenedByCovariantCastTypeParameters(
      @Nullable DeclaredType genericCastSuper,
      int index,
      List<TypeParameterElement> covariantCastTypeParameters) {
    if (genericCastSuper == null) {
      return false;
    }
    List<? extends TypeMirror> typeArgs = genericCastSuper.getTypeArguments();
    return index < typeArgs.size()
        && containsTypeVariable(typeArgs.get(index))
        && mentionsOnlyWideningCovariantCastTypeParameters(
            typeArgs.get(index), covariantCastTypeParameters);
  }

  /**
   * Returns true if every type variable that {@code type} mentions is a covariant type parameter of
   * the class of the cast, and none occurs at a position that is not widening: within the lower
   * bound of a wildcard, as {@code T} does in {@code Outer<? super T>.Inner}, or within a type
   * argument of {@code java.lang.Class}, which {@link TypeHierarchy#isSubtype} ignores. Returns
   * false if {@code type} is or contains an intersection, union, or erroneous type, as {@link
   * #containsTypeVariable} does.
   *
   * <p>If a subtype test shows that a part of a type argument of the expression type is a subtype
   * of the corresponding part of the cast type, and the part is at a widening position, then the
   * type variable of the value at that position is a subtype of the type argument of the cast.
   *
   * @param type a Java type
   * @param covariantCastTypeParameters the type parameters of the class of the cast that are
   *     declared {@link org.checkerframework.framework.qual.Covariant}
   * @return true if every type variable that {@code type} mentions is a covariant type parameter of
   *     the class of the cast at a widening position
   */
  private static boolean mentionsOnlyWideningCovariantCastTypeParameters(
      @Nullable TypeMirror type, List<TypeParameterElement> covariantCastTypeParameters) {
    if (type == null) {
      return true;
    }
    return switch (type.getKind()) {
      case TYPEVAR -> covariantCastTypeParameters.contains(((TypeVariable) type).asElement());
      case INTERSECTION, UNION, ERROR -> false;
      case WILDCARD -> {
        WildcardType wildcard = (WildcardType) type;
        yield !containsTypeVariable(wildcard.getSuperBound())
            && mentionsOnlyWideningCovariantCastTypeParameters(
                wildcard.getExtendsBound(), covariantCastTypeParameters);
      }
      case ARRAY ->
          mentionsOnlyWideningCovariantCastTypeParameters(
              ((ArrayType) type).getComponentType(), covariantCastTypeParameters);
      case DECLARED -> {
        DeclaredType declaredType = (DeclaredType) type;
        if (!mentionsOnlyWideningCovariantCastTypeParameters(
            declaredType.getEnclosingType(), covariantCastTypeParameters)) {
          yield false;
        }
        boolean isClass = TypesUtils.isClass(declaredType);
        for (TypeMirror typeArg : declaredType.getTypeArguments()) {
          if (isClass
              ? containsTypeVariable(typeArg)
              : !mentionsOnlyWideningCovariantCastTypeParameters(
                  typeArg, covariantCastTypeParameters)) {
            yield false;
          }
        }
        yield true;
      }
      default -> true;
    };
  }

  /**
   * Returns the annotated analogue of {@link #genericCastTypeAsSuper}: the supertype of the
   * annotated generic class of {@code castType} whose class is that of {@code exprSuper}, as {@link
   * #uncheckedTypeArgumentsContainAllPermittedTypes} computes it. Unlike the Java type, it keeps
   * the qualifiers that the declarations of the supertypes write on uses of type variables, even
   * through an indirect supertype: for {@code interface Mid<E> extends View2<E, @Nullable E>} and
   * {@code interface W<T> extends Mid<T>}, the result for {@code W} and {@code View2} is {@code
   * View2<T, @Nullable T>}.
   *
   * @param castType the innermost component type of the type of a cast
   * @param exprSuper the innermost component type of the casted expression, viewed as an instance
   *     of a supertype of the class of {@code castType}
   * @return the annotated supertype of the generic class of {@code castType} whose class is that of
   *     {@code exprSuper}, or null if there is none or it is raw
   */
  private @Nullable AnnotatedDeclaredType annotatedGenericCastTypeAsSuper(
      AnnotatedTypeMirror castType, AnnotatedTypeMirror exprSuper) {
    if (castType.getKind() != TypeKind.DECLARED || exprSuper.getKind() != TypeKind.DECLARED) {
      return null;
    }
    TypeElement castElement =
        (TypeElement) ((AnnotatedDeclaredType) castType).getUnderlyingType().asElement();
    TypeElement superElement =
        (TypeElement) ((AnnotatedDeclaredType) exprSuper).getUnderlyingType().asElement();
    if (isRawProjection(castElement.asType(), superElement.asType())) {
      return null;
    }
    return AnnotatedTypes.asSuper(
        atypeFactory,
        atypeFactory.getAnnotatedType(castElement),
        atypeFactory.getAnnotatedType(superElement));
  }

  /**
   * Returns the declarations of the type parameters of the class of {@code castType} and of its
   * enclosing classes, with their annotations, as {@link
   * #uncheckedTypeArgumentsContainAllPermittedTypes} uses them.
   *
   * @param castType the innermost component type of the type of a cast; a declared type
   * @return a map from the element of each type parameter of the class of {@code castType}, or of
   *     an enclosing class, to its declaration
   */
  private Map<Element, AnnotatedTypeVariable> castTypeParameterDeclarations(
      AnnotatedDeclaredType castType) {
    Map<Element, AnnotatedTypeVariable> result = new HashMap<>();
    for (AnnotatedDeclaredType level =
            atypeFactory.getAnnotatedType((TypeElement) castType.getUnderlyingType().asElement());
        level != null;
        level = level.getEnclosingType()) {
      for (AnnotatedTypeMirror typeArg : level.getTypeArguments()) {
        if (typeArg.getKind() == TypeKind.TYPEVAR) {
          AnnotatedTypeVariable typeParameter = (AnnotatedTypeVariable) typeArg;
          result.put(typeParameter.getUnderlyingType().asElement(), typeParameter);
        }
      }
    }
    return result;
  }

  /**
   * Returns the type parameters of the class of {@code castType} that the invariant type arguments
   * of the supertype of the generic class of {@code castType} whose class is that of {@code
   * exprSuper}, and of its enclosing types (see {@link #comparedEnclosingTypes}), determine (see
   * {@link #collectDeterminedTypeVariables}). A position within a covariant type argument does not
   * count. The result omits a type parameter whose type argument in {@code castType} the cast check
   * might not compare completely; see {@link #removeIncompletelyComparedTypeParameters}. This
   * method returns the empty set if {@code exprSuper} is raw, because {@link
   * TypeHierarchy#isSubtype} might not compare the type arguments of a raw type.
   *
   * @param castType the innermost component type of the type of a cast
   * @param exprSuper the innermost component type of the casted expression, viewed as an instance
   *     of a supertype of the class of {@code castType}
   * @return the type parameters of the class of {@code castType} that the invariant type arguments
   *     of its supertype whose class is that of {@code exprSuper} determine
   */
  private Set<Element> invariantlyDeterminedCastTypeParameters(
      AnnotatedTypeMirror castType, AnnotatedTypeMirror exprSuper) {
    if (exprSuper.getKind() != TypeKind.DECLARED
        || ((AnnotatedDeclaredType) exprSuper).isUnderlyingTypeRaw()) {
      return Collections.emptySet();
    }
    AnnotatedDeclaredType genericCastSuper = annotatedGenericCastTypeAsSuper(castType, exprSuper);
    if (genericCastSuper == null || genericCastSuper.isUnderlyingTypeRaw()) {
      return Collections.emptySet();
    }
    Map<Element, AnnotatedTypeVariable> typeParameters =
        castTypeParameterDeclarations((AnnotatedDeclaredType) castType);
    List<AnnotatedDeclaredType> levels = new ArrayList<>();
    levels.add(genericCastSuper);
    levels.addAll(comparedEnclosingTypes(genericCastSuper, (AnnotatedDeclaredType) exprSuper));
    // The cast check compares only the qualifiers of a fixed type argument itself, not those within
    // it, so a fixed type argument determines no type parameter.  These are indexes into the type
    // arguments of genericCastSuper, which is the first element of `levels`.  An enclosing type
    // needs no such test, because areTypeArgumentsContained rejects a cast in which an enclosing
    // type has a fixed type argument.
    Set<Integer> fixedIndexes = fixedCastTypeArgumentIndexes(castType, exprSuper);
    Set<Element> result = new HashSet<>();
    for (int levelIndex = 0; levelIndex < levels.size(); levelIndex++) {
      AnnotatedDeclaredType level = levels.get(levelIndex);
      List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(level);
      List<AnnotatedTypeMirror> genericArgs = level.getTypeArguments();
      for (int i = 0; i < genericArgs.size(); i++) {
        if (!covariantIndexes.contains(i) && !(levelIndex == 0 && fixedIndexes.contains(i))) {
          collectDeterminedTypeVariables(genericArgs.get(i), true, typeParameters, result);
        }
      }
    }
    removeIncompletelyComparedTypeParameters(
        result, (AnnotatedDeclaredType) castType, levels, false, typeParameters);
    return result;
  }

  /**
   * Returns the enclosing types of {@code genericCastSuper} whose type arguments {@link
   * #areTypeArgumentsContained} compares with those of the corresponding enclosing types of {@code
   * exprSuper}: each enclosing type, from the innermost outward, for which {@code exprSuper} has a
   * corresponding enclosing type and neither is raw. For example, for {@code class Both<T> extends
   * Outer<T>.View<T>}, the result for {@code Outer<T>.View<T>} is {@code Outer<T>}, whose invariant
   * type argument determines {@code T}.
   *
   * @param genericCastSuper the result of {@link #annotatedGenericCastTypeAsSuper}
   * @param exprSuper the innermost component type of the casted expression, viewed as an instance
   *     of the class of {@code genericCastSuper}
   * @return the enclosing types of {@code genericCastSuper} whose type arguments are compared with
   *     those of {@code exprSuper}
   */
  private List<AnnotatedDeclaredType> comparedEnclosingTypes(
      AnnotatedDeclaredType genericCastSuper, AnnotatedDeclaredType exprSuper) {
    List<AnnotatedDeclaredType> result = new ArrayList<>();
    for (AnnotatedDeclaredType genericLevel = genericCastSuper.getEnclosingType(),
            exprLevel = exprSuper.getEnclosingType();
        genericLevel != null && exprLevel != null;
        genericLevel = genericLevel.getEnclosingType(), exprLevel = exprLevel.getEnclosingType()) {
      if (!genericLevel.isUnderlyingTypeRaw() && !exprLevel.isUnderlyingTypeRaw()) {
        result.add(genericLevel);
      }
    }
    return result;
  }

  /**
   * Removes from {@code determined} each type parameter whose type argument in {@code castType}
   * {@link TypeHierarchy#isSubtype} might not compare completely at the positions that determine
   * it. {@link TypeHierarchy#isSubtype} compares such a position (see {@link
   * #collectDeterminedTypeVariables}) by structural equality, which compares a wildcard only by its
   * captured erasure, not by its lower bound. For example, for {@code interface B<E> extends V<E>},
   * where only the type parameter of {@code V} is declared {@link
   * org.checkerframework.framework.qual.Covariant}, a {@code B<List<? super @Untainted String>>}
   * passes the comparison with {@code B<List<? super @Tainted String>>}, so {@code E} is not
   * determined. This method keeps a type parameter whose type argument has no wildcard within it
   * (see {@link #isComparedCompletelyByEquality}), or that is a wildcard whose bounds have none, if
   * the type parameter is a type argument at an invariant position that {@link
   * TypeHierarchy#isSubtype} compares by containment, which compares the bounds of the wildcard.
   *
   * @param determined a set of type parameters of the class of {@code castType}; this method
   *     modifies it
   * @param castType the innermost component type of the type of a cast
   * @param genericLevels a result of {@link #annotatedGenericCastTypeAsSuper} for {@code castType},
   *     and its enclosing types whose type arguments the cast check compares; see {@link
   *     #comparedEnclosingTypes}
   * @param includeCovariantArgs true if a position within a covariant type argument of an element
   *     of {@code genericLevels} counts
   * @param typeParameters the declarations of the type parameters of the class of the cast; see
   *     {@link #castTypeParameterDeclarations}
   */
  private void removeIncompletelyComparedTypeParameters(
      Set<Element> determined,
      AnnotatedDeclaredType castType,
      List<AnnotatedDeclaredType> genericLevels,
      boolean includeCovariantArgs,
      Map<Element, AnnotatedTypeVariable> typeParameters) {
    Set<Element> comparedByContainment = new HashSet<>();
    for (AnnotatedDeclaredType level : genericLevels) {
      collectContainmentComparedTypeVariables(
          level, includeCovariantArgs, typeParameters, comparedByContainment);
    }
    removeIncompletelyComparedTypeParameters(determined, castType, comparedByContainment);
  }

  /**
   * Implements {@link #removeIncompletelyComparedTypeParameters(Set, AnnotatedDeclaredType, List,
   * boolean, Map)}, given the type parameters that are compared by containment.
   *
   * @param determined a set of type parameters of the class of {@code castType}; this method
   *     modifies it
   * @param castType the innermost component type of the type of a cast
   * @param comparedByContainment the type parameters that are type arguments at an invariant
   *     position that {@link TypeHierarchy#isSubtype} compares by containment; see {@link
   *     #collectContainmentComparedTypeVariables}
   */
  private void removeIncompletelyComparedTypeParameters(
      Set<Element> determined, AnnotatedDeclaredType castType, Set<Element> comparedByContainment) {
    if (determined.isEmpty()) {
      return;
    }
    // The type argument of castType for each type parameter of its class and enclosing classes.
    Map<Element, AnnotatedTypeMirror> castTypeArgs = new HashMap<>();
    AnnotatedDeclaredType genericCastType =
        atypeFactory.getAnnotatedType((TypeElement) castType.getUnderlyingType().asElement());
    for (AnnotatedDeclaredType castLevel = castType, genericLevel = genericCastType;
        castLevel != null && genericLevel != null;
        castLevel = castLevel.getEnclosingType(), genericLevel = genericLevel.getEnclosingType()) {
      List<AnnotatedTypeMirror> typeArgs = castLevel.getTypeArguments();
      List<AnnotatedTypeMirror> genericArgs = genericLevel.getTypeArguments();
      if (typeArgs.size() != genericArgs.size()) {
        continue;
      }
      for (int i = 0; i < typeArgs.size(); i++) {
        if (genericArgs.get(i).getKind() == TypeKind.TYPEVAR) {
          castTypeArgs.put(
              ((AnnotatedTypeVariable) genericArgs.get(i)).getUnderlyingType().asElement(),
              typeArgs.get(i));
        }
      }
    }
    determined.removeIf(typeParameter -> {
      AnnotatedTypeMirror typeArg = castTypeArgs.get(typeParameter);
      if (typeArg == null) {
        return true;
      }
      if (isComparedCompletelyByEquality(typeArg)) {
        return false;
      }
      if (typeArg.getKind() != TypeKind.WILDCARD
          || !comparedByContainment.contains(typeParameter)) {
        return true;
      }
      AnnotatedWildcardType wildcard = (AnnotatedWildcardType) typeArg;
      return !isComparedCompletelyByEquality(wildcard.getExtendsBound())
          || !isComparedCompletelyByEquality(wildcard.getSuperBound());
    });
  }

  /**
   * Adds to {@code result} the element of each type variable that is a type argument at an
   * invariant position of a declared type that {@link TypeHierarchy#isSubtype} compares by
   * subtyping: {@code type} itself and, if {@code includeCovariantArgs} is true, a covariant type
   * argument that is not a wildcard, or the component of such an array if array components are
   * covariant. {@link TypeHierarchy#isSubtype} compares such a type argument by containment, which
   * compares the bounds of a wildcard. As {@link #collectDeterminedTypeVariables} does, this method
   * ignores a use of a type variable whose primary qualifiers differ from those of its declaration.
   *
   * @param type a part of a result of {@link #annotatedGenericCastTypeAsSuper} that {@link
   *     TypeHierarchy#isSubtype} compares by subtyping
   * @param includeCovariantArgs true if a position within a covariant type argument counts
   * @param typeParameters the declarations of the type parameters of the class of the cast; see
   *     {@link #castTypeParameterDeclarations}
   * @param result the set to which to add the elements of the type variables
   */
  private void collectContainmentComparedTypeVariables(
      AnnotatedTypeMirror type,
      boolean includeCovariantArgs,
      Map<Element, AnnotatedTypeVariable> typeParameters,
      Set<Element> result) {
    switch (type.getKind()) {
      case ARRAY -> {
        if (includeCovariantArgs && !typeHierarchy.hasInvariantArrayComponents()) {
          collectContainmentComparedTypeVariables(
              ((AnnotatedArrayType) type).getComponentType(), true, typeParameters, result);
        }
      }
      case DECLARED -> {
        AnnotatedDeclaredType declaredType = (AnnotatedDeclaredType) type;
        if (declaredType.isUnderlyingTypeRaw()
            || TypesUtils.isClass(declaredType.getUnderlyingType())) {
          return;
        }
        List<AnnotatedTypeMirror> typeArgs = declaredType.getTypeArguments();
        List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(declaredType);
        for (int i = 0; i < typeArgs.size(); i++) {
          AnnotatedTypeMirror typeArg = typeArgs.get(i);
          if (covariantIndexes.contains(i)) {
            if (includeCovariantArgs) {
              collectContainmentComparedTypeVariables(typeArg, true, typeParameters, result);
            }
          } else if (typeArg.getKind() == TypeKind.TYPEVAR) {
            Element typeVarElement =
                ((AnnotatedTypeVariable) typeArg).getUnderlyingType().asElement();
            AnnotatedTypeVariable typeParameter = typeParameters.get(typeVarElement);
            if (typeParameter != null
                && AnnotationUtils.areSame(
                    typeArg.getPrimaryAnnotations(), typeParameter.getPrimaryAnnotations())) {
              result.add(typeVarElement);
            }
          }
        }
      }
      default -> {
        // Another type has no type argument that is compared by containment.
      }
    }
  }

  /**
   * Returns true if structural equality, which {@link TypeHierarchy#isSubtype} uses to compare an
   * invariant type argument that is not a wildcard, and {@link
   * #areNestedEnclosingTypeArgumentsCompatible}, which compares the type arguments of enclosing
   * types, together compare every qualifier within {@code type} with that of another type with the
   * same Java type. That holds unless {@code type} contains a wildcard or a captured type variable,
   * which structural equality compares only by its erasure. This method ignores the type arguments
   * of {@code java.lang.Class}, whose qualifiers never matter. This method is conservative: it
   * returns false for an intersection or a union.
   *
   * @param type a type argument of the type of a cast, or a part of one
   * @return true if the cast check compares every qualifier within {@code type}, except those
   *     within a type argument of {@code java.lang.Class}
   */
  private static boolean isComparedCompletelyByEquality(AnnotatedTypeMirror type) {
    switch (type.getKind()) {
      case WILDCARD, INTERSECTION, UNION -> {
        return false;
      }
      case TYPEVAR -> {
        return !TypesUtils.isCapturedTypeVariable(type.getUnderlyingType());
      }
      case ARRAY -> {
        return isComparedCompletelyByEquality(((AnnotatedArrayType) type).getComponentType());
      }
      case DECLARED -> {
        AnnotatedDeclaredType declaredType = (AnnotatedDeclaredType) type;
        if (TypesUtils.isClass(declaredType.getUnderlyingType())) {
          return true;
        }
        for (AnnotatedDeclaredType level = declaredType;
            level != null;
            level = level.getEnclosingType()) {
          for (AnnotatedTypeMirror typeArg : level.getTypeArguments()) {
            if (!isComparedCompletelyByEquality(typeArg)) {
              return false;
            }
          }
        }
        return true;
      }
      default -> {
        return true;
      }
    }
  }

  /**
   * Returns the type parameters of the class of {@code castType} that some position determines (see
   * {@link #collectDeterminedTypeVariables}) in the supertype of the generic class of {@code
   * castType} whose class is that of {@code exprSuper}, or in its enclosing types (see {@link
   * #comparedEnclosingTypes}), including a position within a covariant type argument. The result
   * omits a type parameter whose type argument in {@code castType} the cast check might not compare
   * completely; see {@link #removeIncompletelyComparedTypeParameters}.
   *
   * @param castType the innermost component type of the type of a cast
   * @param exprSuper the innermost component type of the casted expression, viewed as an instance
   *     of a supertype of the class of {@code castType}
   * @return the type parameters of the class of {@code castType} that some position determines in
   *     its supertype whose class is that of {@code exprSuper}
   */
  private Set<Element> determinedCastTypeParameters(
      AnnotatedTypeMirror castType, AnnotatedTypeMirror exprSuper) {
    AnnotatedDeclaredType genericCastSuper = annotatedGenericCastTypeAsSuper(castType, exprSuper);
    if (genericCastSuper == null) {
      return Collections.emptySet();
    }
    Map<Element, AnnotatedTypeVariable> typeParameters =
        castTypeParameterDeclarations((AnnotatedDeclaredType) castType);
    Set<Element> result = new HashSet<>();
    List<AnnotatedDeclaredType> levels = new ArrayList<>();
    levels.add(genericCastSuper);
    // annotatedGenericCastTypeAsSuper returned non-null, so exprSuper is a declared type.
    levels.addAll(comparedEnclosingTypes(genericCastSuper, (AnnotatedDeclaredType) exprSuper));
    // As in invariantlyDeterminedCastTypeParameters, a fixed type argument determines no type
    // parameter, and these are indexes into the type arguments of the first element of `levels`.
    Set<Integer> fixedIndexes = fixedCastTypeArgumentIndexes(castType, exprSuper);
    for (int levelIndex = 0; levelIndex < levels.size(); levelIndex++) {
      AnnotatedDeclaredType level = levels.get(levelIndex);
      if (level.isUnderlyingTypeRaw() || TypesUtils.isClass(level.getUnderlyingType())) {
        continue;
      }
      // Examine the type arguments of `level` rather than `level` itself, whose enclosing types are
      // in `levels` only if they are compared.
      List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(level);
      List<AnnotatedTypeMirror> genericArgs = level.getTypeArguments();
      for (int i = 0; i < genericArgs.size(); i++) {
        if (levelIndex == 0 && fixedIndexes.contains(i)) {
          continue;
        }
        collectDeterminedTypeVariables(
            genericArgs.get(i), !covariantIndexes.contains(i), typeParameters, result);
      }
    }
    removeIncompletelyComparedTypeParameters(
        result, (AnnotatedDeclaredType) castType, levels, true, typeParameters);
    return result;
  }

  /**
   * Returns true if {@code type} mentions a type variable. A wildcard mentions a type variable if
   * one of its bounds does, so {@code List<?>} mentions none, but {@code List<? extends T>} does.
   * This method also returns true if {@code type} is or contains an intersection, union, or
   * erroneous type, none of which a declaration fixes.
   *
   * @param type a Java type
   * @return true if {@code type} mentions a type variable, or is or contains an intersection,
   *     union, or erroneous type
   */
  private static boolean containsTypeVariable(@Nullable TypeMirror type) {
    if (type == null) {
      return false;
    }
    return switch (type.getKind()) {
      case TYPEVAR, INTERSECTION, UNION, ERROR -> true;
      case WILDCARD -> {
        WildcardType wildcard = (WildcardType) type;
        yield containsTypeVariable(wildcard.getExtendsBound())
            || containsTypeVariable(wildcard.getSuperBound());
      }
      case ARRAY -> containsTypeVariable(((ArrayType) type).getComponentType());
      case DECLARED -> {
        DeclaredType declaredType = (DeclaredType) type;
        if (containsTypeVariable(declaredType.getEnclosingType())) {
          yield true;
        }
        for (TypeMirror typeArg : declaredType.getTypeArguments()) {
          if (containsTypeVariable(typeArg)) {
            yield true;
          }
        }
        yield false;
      }
      default -> false;
    };
  }

  /**
   * How {@link #areTypeArgumentsContained} compares a type argument whose type parameter is
   * declared {@link org.checkerframework.framework.qual.Covariant}, such as the type argument of
   * {@code View<T>} for {@code @Covariant(0) interface View<T>}.
   */
  private enum CovariantTypeArgumentComparison {
    /**
     * The type argument of the cast type must be a supertype of that of the expression type, as
     * {@link TypeHierarchy#isSubtype} requires.
     */
    COVARIANT,
    /**
     * The type argument of the cast type must contain that of the expression type, as if the type
     * parameter were invariant.
     */
    INVARIANT,
    /**
     * The type argument of the expression type is only an upper bound on that of the value, so the
     * type argument of the cast type must contain every subtype of it. For example, a value of type
     * {@code View<@Nullable String>} can be a {@code ViewB<@NonNull String>}, so it is not
     * necessarily a {@code ViewB<@Nullable String>}.
     */
    UPPER_BOUND
  }

  /**
   * Returns true if {@code determined} contains the element of every type variable that {@code
   * type} mentions. Returns false if {@code type} is or contains an intersection, union, or
   * erroneous type, as {@link #containsTypeVariable} does.
   *
   * @param type a Java type
   * @param determined the elements of the type variables that an invariant position determines; see
   *     {@link #collectDeterminedTypeVariables}
   * @return true if {@code determined} contains the element of every type variable that {@code
   *     type} mentions
   */
  private static boolean areTypeVariablesDetermined(
      @Nullable TypeMirror type, Set<Element> determined) {
    if (type == null) {
      return true;
    }
    return switch (type.getKind()) {
      case TYPEVAR -> determined.contains(((TypeVariable) type).asElement());
      case INTERSECTION, UNION, ERROR -> false;
      case WILDCARD -> {
        WildcardType wildcard = (WildcardType) type;
        yield areTypeVariablesDetermined(wildcard.getExtendsBound(), determined)
            && areTypeVariablesDetermined(wildcard.getSuperBound(), determined);
      }
      case ARRAY -> areTypeVariablesDetermined(((ArrayType) type).getComponentType(), determined);
      case DECLARED -> {
        DeclaredType declaredType = (DeclaredType) type;
        if (!areTypeVariablesDetermined(declaredType.getEnclosingType(), determined)) {
          yield false;
        }
        for (TypeMirror typeArg : declaredType.getTypeArguments()) {
          if (!areTypeVariablesDetermined(typeArg, determined)) {
            yield false;
          }
        }
        yield true;
      }
      default -> true;
    };
  }

  /**
   * Adds to {@code result} the element of each type variable that {@code type} mentions at a
   * position that determines it. A position is determined if it is within an invariant type
   * argument of a declared type, or within an array component if array components are invariant
   * (see {@link TypeHierarchy#hasInvariantArrayComponents}), other than within a wildcard. For
   * example, for {@code interface Both<T> extends View2<T, T>}, where only the first type parameter
   * of {@code View2} is declared {@link org.checkerframework.framework.qual.Covariant}, the second
   * type argument of {@code View2<T, T>} determines {@code T}: {@link TypeHierarchy#isSubtype}
   * compares it invariantly, so every {@code Both} that is a {@code View2<A, B>} is a {@code
   * Both<B>}.
   *
   * <p>A use of a type variable whose primary qualifiers differ from those of the declaration of
   * the type variable, such as {@code @Nullable T}, overwrites the qualifiers of its type argument,
   * so it does not determine them; this method ignores it. This method examines the annotated type,
   * not the Java type, because javac drops such a qualifier when it substitutes into an indirect
   * supertype; see {@link #annotatedGenericCastTypeAsSuper}. The type arguments of a {@code
   * java.lang.Class} that is compared by subtyping, which ignores them, determine no type variable.
   *
   * <p>The type arguments of an enclosing type, as {@code T} in {@code Outer<T>.Inner}, determine
   * type variables as those of {@code type} itself do, because {@link
   * #areNestedEnclosingTypeArgumentsCompatible} compares them. It does not compare those within a
   * type argument of {@code java.lang.Class}, so such an enclosing type determines no type
   * variable. For example, {@code Class<Outer<T>.Inner>} does not determine {@code T}, but {@code
   * Class<Map<T, Outer<T>.Inner>>} does, because structural equality compares the first type
   * argument of {@code Map}. (The callers examine the enclosing types of the supertype itself
   * separately; see {@link #comparedEnclosingTypes}.)
   *
   * @param type an annotated type, which is a part of a result of {@link
   *     #annotatedGenericCastTypeAsSuper}
   * @param determined true if {@code type} is at a position that is determined, which {@link
   *     TypeHierarchy#isSubtype} compares by structural equality
   * @param typeParameters the declarations of the type parameters of the class of the cast; see
   *     {@link #castTypeParameterDeclarations}
   * @param result the set to which to add the elements of the type variables that {@code type}
   *     determines
   */
  private void collectDeterminedTypeVariables(
      AnnotatedTypeMirror type,
      boolean determined,
      Map<Element, AnnotatedTypeVariable> typeParameters,
      Set<Element> result) {
    collectDeterminedTypeVariables(type, determined, true, typeParameters, result);
  }

  /**
   * Implements {@link #collectDeterminedTypeVariables(AnnotatedTypeMirror, boolean, Map, Set)}.
   *
   * @param type an annotated type, which is a part of a result of {@link
   *     #annotatedGenericCastTypeAsSuper}
   * @param determined true if {@code type} is at a position that is determined, which {@link
   *     TypeHierarchy#isSubtype} compares by structural equality
   * @param searchEnclosingType true if {@code type} is not within a type argument of {@code
   *     java.lang.Class}, so that the cast check compares the type arguments of its enclosing type
   * @param typeParameters the declarations of the type parameters of the class of the cast; see
   *     {@link #castTypeParameterDeclarations}
   * @param result the set to which to add the elements of the type variables that {@code type}
   *     determines
   */
  private void collectDeterminedTypeVariables(
      AnnotatedTypeMirror type,
      boolean determined,
      boolean searchEnclosingType,
      Map<Element, AnnotatedTypeVariable> typeParameters,
      Set<Element> result) {
    switch (type.getKind()) {
      case TYPEVAR -> {
        if (!determined) {
          return;
        }
        Element typeVarElement = ((AnnotatedTypeVariable) type).getUnderlyingType().asElement();
        AnnotatedTypeVariable typeParameter = typeParameters.get(typeVarElement);
        if (typeParameter != null
            && AnnotationUtils.areSame(
                type.getPrimaryAnnotations(), typeParameter.getPrimaryAnnotations())) {
          result.add(typeVarElement);
        }
      }
      case ARRAY ->
          // TypeHierarchy#isSubtype compares invariant array components by structural equality.
          collectDeterminedTypeVariables(
              ((AnnotatedArrayType) type).getComponentType(),
              determined || typeHierarchy.hasInvariantArrayComponents(),
              searchEnclosingType,
              typeParameters,
              result);
      case DECLARED -> {
        AnnotatedDeclaredType declaredType = (AnnotatedDeclaredType) type;
        List<AnnotatedTypeMirror> typeArgs = declaredType.getTypeArguments();
        boolean isClass = TypesUtils.isClass(declaredType.getUnderlyingType());
        // Subtyping ignores the type arguments of java.lang.Class, so they determine no type
        // variable.  Structural equality, which TypeHierarchy#isSubtype uses at a determined
        // position, compares them.
        if (declaredType.isUnderlyingTypeRaw() || (isClass && !determined)) {
          return;
        }
        List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(declaredType);
        for (int i = 0; i < typeArgs.size(); i++) {
          // A wildcard does not determine the type variables within its bounds; the default case
          // below ignores it.  areNestedEnclosingTypeArgumentsCompatible does not examine the type
          // arguments of Class.
          collectDeterminedTypeVariables(
              typeArgs.get(i),
              determined || !covariantIndexes.contains(i),
              searchEnclosingType && !isClass,
              typeParameters,
              result);
        }
        AnnotatedDeclaredType enclosingType = declaredType.getEnclosingType();
        if (searchEnclosingType && enclosingType != null) {
          collectDeterminedTypeVariables(enclosingType, determined, true, typeParameters, result);
        }
      }
      default -> {
        // Another type, such as a wildcard, determines no type variable.
      }
    }
  }

  /**
   * Returns the top qualifiers of the hierarchies in which {@code type} is annotated with a
   * qualifier of the checker or with an alias of one. A use of a type variable that is so
   * annotated, such as {@code @Nullable T}, overwrites the qualifier of its type argument in those
   * hierarchies.
   *
   * @param type a Java type
   * @return the top qualifiers of the hierarchies in which {@code type} is annotated
   */
  private AnnotationMirrorSet annotatedHierarchies(TypeMirror type) {
    AnnotationMirrorSet result = new AnnotationMirrorSet();
    for (AnnotationMirror anno : type.getAnnotationMirrors()) {
      AnnotationMirror canonical = atypeFactory.canonicalAnnotation(anno, type);
      if (atypeFactory.isSupportedQualifier(canonical)) {
        result.add(qualHierarchy.getTopAnnotation(canonical));
      }
    }
    return result;
  }

  /**
   * Returns a copy of {@code castSuper} in which the type arguments of the innermost component type
   * at the indexes that {@link #determinedCovariantTypeArgumentIndexes} returns are replaced by
   * those of the innermost component type of {@code exprSuper}. This method obtains the innermost
   * component types by removing array levels from {@code exprSuper} and {@code castSuper} while
   * both are arrays, and from {@code castType} while it is an array. Returns {@code castSuper}
   * itself if the innermost component types of {@code exprSuper} and {@code castSuper} are not both
   * declared types or if nothing is replaced.
   *
   * <p>This method also replaces the enclosing type of the innermost component type by that of
   * {@code exprSuper}, so that {@link TypeHierarchy#isSubtype} does not compare the type arguments
   * of enclosing types. It would compare a covariant one even if the invariant type arguments
   * determine it. The caller must compare them by calling {@link
   * #areInnermostComponentTypeArgumentsContained}.
   *
   * @param exprSuper the type of the casted expression, viewed as an instance of the class of
   *     {@code castSuper}
   * @param castSuper a supertype of the type of the cast, or that type itself
   * @param castType the type of a cast
   * @param determinedByOtherBounds the type parameters of the class of the innermost component type
   *     of {@code castType} that the invariant type arguments of other expression bounds determine;
   *     see {@link #invariantlyDeterminedByDowncasts}
   * @return a copy of {@code castSuper} in which the determined covariant type arguments and the
   *     enclosing type of the innermost component type are those of {@code exprSuper}, or {@code
   *     castSuper} itself
   */
  private AnnotatedTypeMirror withDeterminedCovariantTypeArgumentsOf(
      AnnotatedTypeMirror exprSuper,
      AnnotatedTypeMirror castSuper,
      AnnotatedTypeMirror castType,
      Set<Element> determinedByOtherBounds) {
    int arrayLevels = 0;
    AnnotatedTypeMirror castSuperComponent = castSuper;
    while (exprSuper.getKind() == TypeKind.ARRAY
        && castSuperComponent.getKind() == TypeKind.ARRAY) {
      exprSuper = ((AnnotatedArrayType) exprSuper).getComponentType();
      castSuperComponent = ((AnnotatedArrayType) castSuperComponent).getComponentType();
      arrayLevels++;
    }
    while (castType.getKind() == TypeKind.ARRAY) {
      castType = ((AnnotatedArrayType) castType).getComponentType();
    }
    if (exprSuper.getKind() != TypeKind.DECLARED
        || castSuperComponent.getKind() != TypeKind.DECLARED) {
      return castSuper;
    }
    Set<Integer> indexes =
        determinedCovariantTypeArgumentIndexes(
            (AnnotatedDeclaredType) exprSuper,
            (AnnotatedDeclaredType) castSuperComponent,
            castType,
            determinedByOtherBounds);
    Map<Integer, AnnotationMirrorSet> fixedHierarchies =
        declarationFixedHierarchies(
            (AnnotatedDeclaredType) exprSuper,
            (AnnotatedDeclaredType) castSuperComponent,
            castType,
            indexes);
    Map<Integer, AnnotatedTypeMirror> fixedPartArgs =
        typeArgumentsWithDeclarationFixedPartsOf(
            (AnnotatedDeclaredType) exprSuper,
            (AnnotatedDeclaredType) castSuperComponent,
            genericCastTypeAsSuper(castType, exprSuper),
            annotatedGenericCastTypeAsSuper(castType, exprSuper),
            declarationFixedPartsContext(castType, exprSuper, determinedByOtherBounds),
            indexes);
    AnnotatedDeclaredType exprEnclosing = ((AnnotatedDeclaredType) exprSuper).getEnclosingType();
    boolean replaceEnclosing =
        exprEnclosing != null
            && ((AnnotatedDeclaredType) castSuperComponent).getEnclosingType() != null;
    if (indexes.isEmpty()
        && fixedHierarchies.isEmpty()
        && fixedPartArgs.isEmpty()
        && !replaceEnclosing) {
      return castSuper;
    }
    // Copy castSuper only if something is replaced.
    AnnotatedTypeMirror result = castSuper.deepCopy();
    AnnotatedTypeMirror resultComponent = result;
    for (int i = 0; i < arrayLevels; i++) {
      resultComponent = ((AnnotatedArrayType) resultComponent).getComponentType();
    }
    replaceTypeArguments(
        (AnnotatedDeclaredType) exprSuper, (AnnotatedDeclaredType) resultComponent, indexes);
    adoptDeclarationFixedQualifiers(
        (AnnotatedDeclaredType) exprSuper,
        (AnnotatedDeclaredType) resultComponent,
        fixedHierarchies);
    if (!fixedPartArgs.isEmpty()) {
      AnnotatedDeclaredType resultDeclared = (AnnotatedDeclaredType) resultComponent;
      List<AnnotatedTypeMirror> newArgs = new ArrayList<>(resultDeclared.getTypeArguments());
      for (Map.Entry<Integer, AnnotatedTypeMirror> entry : fixedPartArgs.entrySet()) {
        newArgs.set(entry.getKey(), entry.getValue());
      }
      resultDeclared.setTypeArguments(newArgs);
    }
    if (replaceEnclosing) {
      ((AnnotatedDeclaredType) resultComponent).setEnclosingType(exprEnclosing);
    }
    return result;
  }

  /**
   * Returns, for each covariant type argument of {@code castLevel} whose index is not in {@code
   * excludedIndexes}, that type argument with each part that the declaration of the class of the
   * cast fixes or that the invariant type arguments determine replaced by the corresponding part of
   * {@code exprLevel}; see {@link #withDeclarationFixedParts}. Every value of the class of the cast
   * has those parts, so {@link TypeHierarchy#isSubtype} need not compare them. For example, for
   * {@code interface Child<T> extends View<Pair<@NonNull String, T>>}, where {@code View} is
   * covariant and {@code Pair} is covariant only in its first type parameter, a {@code
   * View<Pair<@Nullable String, @NonNull String>>} that is a {@code Child} is a {@code
   * Child<@NonNull String>}, although the type argument {@code Pair<@Nullable String, @NonNull
   * String>} is not a subtype of {@code Pair<@NonNull String, @NonNull String>}. The second type
   * argument of {@code Pair} is still compared.
   *
   * <p>The result omits an index whose type argument has no such part.
   *
   * @param exprLevel the innermost component type of the casted expression, viewed as an instance
   *     of the class of {@code castLevel}, or the enclosing type of it that corresponds to {@code
   *     castLevel}
   * @param castLevel the innermost component type of a supertype of the type of the cast, or of
   *     that type itself, or an enclosing type of it
   * @param genericLevel the level of the result of {@link #genericCastTypeAsSuper} that corresponds
   *     to {@code castLevel}, or null if it is unknown
   * @param annotatedGenericLevel the level of the result of {@link
   *     #annotatedGenericCastTypeAsSuper} that corresponds to {@code castLevel}, or null if it is
   *     unknown
   * @param context what {@link #withDeclarationFixedParts} needs to know about the class of the
   *     cast
   * @param excludedIndexes the indexes to omit, such as those that {@link
   *     #determinedCovariantTypeArgumentIndexes} returns
   * @return a map from the index of a covariant type argument of {@code castLevel} to that type
   *     argument with the parts that the declaration fixes replaced by those of {@code exprLevel}
   */
  @SuppressWarnings("interning:not.interned") // is the result the argument itself?
  private Map<Integer, AnnotatedTypeMirror> typeArgumentsWithDeclarationFixedPartsOf(
      AnnotatedDeclaredType exprLevel,
      AnnotatedDeclaredType castLevel,
      @Nullable DeclaredType genericLevel,
      @Nullable AnnotatedDeclaredType annotatedGenericLevel,
      DeclarationFixedPartsContext context,
      Set<Integer> excludedIndexes) {
    if (genericLevel == null
        || exprLevel.isUnderlyingTypeRaw()
        || castLevel.isUnderlyingTypeRaw()) {
      return Collections.emptyMap();
    }
    List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(castLevel);
    if (covariantIndexes.isEmpty()) {
      return Collections.emptyMap();
    }
    List<AnnotatedTypeMirror> exprArgs = exprLevel.getTypeArguments();
    List<AnnotatedTypeMirror> castArgs = castLevel.getTypeArguments();
    List<? extends TypeMirror> genericArgs = genericLevel.getTypeArguments();
    int numCastArgs = castArgs.size();
    if (exprArgs.size() != numCastArgs || genericArgs.size() != numCastArgs) {
      return Collections.emptyMap();
    }
    List<AnnotatedTypeMirror> annotatedGenericArgs =
        correspondingTypeArguments(annotatedGenericLevel, numCastArgs);
    Map<Integer, AnnotatedTypeMirror> result = new HashMap<>();
    for (int i : covariantIndexes) {
      if (i < 0 || i >= numCastArgs || excludedIndexes.contains(i)) {
        continue;
      }
      AnnotatedTypeMirror castArg = castArgs.get(i);
      // withDeclarationFixedParts replaces the fixed parts of its first argument by those of its
      // second, so pass the cast's type argument first.
      AnnotatedTypeMirror newArg =
          withDeclarationFixedParts(
              castArg,
              exprArgs.get(i),
              genericArgs.get(i),
              annotatedGenericArgs == null ? null : annotatedGenericArgs.get(i),
              context);
      if (newArg != castArg) {
        result.put(i, newArg);
      }
    }
    return result;
  }

  /**
   * What {@link #withDeclarationFixedParts} needs to know about the class of a cast.
   *
   * @param determined the type parameters of the class of the cast that the invariant type
   *     arguments determine (see {@link #invariantlyDeterminedCastTypeParameters}), or that the
   *     invariant type arguments of other expression bounds determine (see {@link
   *     #invariantlyDeterminedByDowncasts})
   * @param typeParameters the declarations of the type parameters of the class of the cast and of
   *     its enclosing classes; see {@link #castTypeParameterDeclarations}
   */
  private record DeclarationFixedPartsContext(
      Set<Element> determined, Map<Element, AnnotatedTypeVariable> typeParameters) {}

  /**
   * Returns what {@link #withDeclarationFixedParts} needs to know about the class of {@code
   * castType}.
   *
   * @param castType the innermost component type of the type of a cast
   * @param exprSuper the innermost component type of the casted expression, viewed as an instance
   *     of a supertype of the class of {@code castType}
   * @param determinedByOtherBounds the type parameters of the class of {@code castType} that the
   *     invariant type arguments of other expression bounds determine; see {@link
   *     #invariantlyDeterminedByDowncasts}
   * @return what {@link #withDeclarationFixedParts} needs to know about the class of {@code
   *     castType}
   */
  private DeclarationFixedPartsContext declarationFixedPartsContext(
      AnnotatedTypeMirror castType,
      AnnotatedTypeMirror exprSuper,
      Set<Element> determinedByOtherBounds) {
    Set<Element> determined = new HashSet<>(determinedByOtherBounds);
    determined.addAll(invariantlyDeterminedCastTypeParameters(castType, exprSuper));
    Map<Element, AnnotatedTypeVariable> typeParameters =
        castType.getKind() == TypeKind.DECLARED
            ? castTypeParameterDeclarations((AnnotatedDeclaredType) castType)
            : Collections.emptyMap();
    return new DeclarationFixedPartsContext(determined, typeParameters);
  }

  /**
   * Returns the type arguments of {@code type}, if it is a declared type that is not raw and that
   * has {@code numTypeArgs} type arguments.
   *
   * @param type an annotated type, or null
   * @param numTypeArgs the expected number of type arguments
   * @return the type arguments of {@code type}, or null if {@code type} is null, is not a declared
   *     type, is raw, or does not have {@code numTypeArgs} type arguments
   */
  private static @Nullable List<AnnotatedTypeMirror> correspondingTypeArguments(
      @Nullable AnnotatedTypeMirror type, int numTypeArgs) {
    if (type instanceof AnnotatedDeclaredType declaredType
        && !declaredType.isUnderlyingTypeRaw()
        && declaredType.getTypeArguments().size() == numTypeArgs) {
      return declaredType.getTypeArguments();
    }
    return null;
  }

  /**
   * Returns the top qualifiers of the hierarchies in which the use {@code use} of a type variable
   * overwrites the qualifier of its type argument: those in which {@code use} has a primary
   * qualifier that differs from that of the declaration of the type variable. As in {@link
   * #collectDeterminedTypeVariables}, a use whose qualifier is that of the declaration of the type
   * variable does not overwrite the qualifier of its type argument.
   *
   * @param use a use of a type variable, within a result of {@link
   *     #annotatedGenericCastTypeAsSuper}
   * @param typeParameters the declarations of the type parameters of the class of the cast; see
   *     {@link #castTypeParameterDeclarations}
   * @return the top qualifiers of the hierarchies in which {@code use} overwrites the qualifier of
   *     its type argument, or the empty set if the type variable is not a type parameter of the
   *     class of the cast
   */
  private AnnotationMirrorSet overwrittenHierarchies(
      AnnotatedTypeVariable use, Map<Element, AnnotatedTypeVariable> typeParameters) {
    AnnotatedTypeVariable typeParameter = typeParameters.get(use.getUnderlyingType().asElement());
    AnnotationMirrorSet tops = new AnnotationMirrorSet();
    if (typeParameter == null) {
      return tops;
    }
    for (AnnotationMirror anno : use.getPrimaryAnnotations()) {
      AnnotationMirror top = qualHierarchy.getTopAnnotation(anno);
      AnnotationMirror declared = typeParameter.getPrimaryAnnotationInHierarchy(top);
      if (declared == null || !AnnotationUtils.areSame(anno, declared)) {
        tops.add(top);
      }
    }
    return tops;
  }

  /**
   * Returns, for each covariant type argument of {@code castSuper} whose index is not in {@code
   * excludedIndexes}, the top qualifiers of the hierarchies in which the declaration of the class
   * of the cast fixes its primary qualifier. The declaration fixes it if the corresponding type
   * argument of the annotated supertype of the generic class of the cast (see {@link
   * #annotatedGenericCastTypeAsSuper}) is a use of a type variable that is annotated in that
   * hierarchy, as the first type argument of {@code interface W<E> extends V<@NonNull E, E>}. Every
   * value of the class of the cast has that qualifier there, whatever the type argument for {@code
   * E}, and the cast type viewed as a {@code V} has it too, so the qualifier of the type argument
   * of the casted expression in that hierarchy does not matter. This method uses the annotated
   * supertype, because javac drops such a qualifier when it substitutes into an indirect supertype,
   * as for {@code interface X<T> extends W<T>}.
   *
   * <p>The result omits an index for which there is no such hierarchy.
   *
   * @param exprSuper the innermost component type of the casted expression, viewed as an instance
   *     of the class of {@code castSuper}
   * @param castSuper the innermost component type of a supertype of the type of the cast, or of
   *     that type itself
   * @param castType the innermost component type of the type of a cast
   * @param excludedIndexes the indexes to omit, such as those that {@link
   *     #determinedCovariantTypeArgumentIndexes} returns
   * @return a map from the index of a covariant type argument to the top qualifiers of the
   *     hierarchies in which the declaration of the class of the cast fixes its primary qualifier
   */
  private Map<Integer, AnnotationMirrorSet> declarationFixedHierarchies(
      AnnotatedDeclaredType exprSuper,
      AnnotatedDeclaredType castSuper,
      AnnotatedTypeMirror castType,
      Set<Integer> excludedIndexes) {
    if (castType.getKind() != TypeKind.DECLARED
        || exprSuper.isUnderlyingTypeRaw()
        || castSuper.isUnderlyingTypeRaw()) {
      return Collections.emptyMap();
    }
    List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(castSuper);
    if (covariantIndexes.isEmpty()) {
      return Collections.emptyMap();
    }
    AnnotatedDeclaredType genericCastSuper = annotatedGenericCastTypeAsSuper(castType, exprSuper);
    if (genericCastSuper == null || genericCastSuper.isUnderlyingTypeRaw()) {
      return Collections.emptyMap();
    }
    List<AnnotatedTypeMirror> genericArgs = genericCastSuper.getTypeArguments();
    int numCastArgs = castSuper.getTypeArguments().size();
    if (exprSuper.getTypeArguments().size() != numCastArgs || genericArgs.size() != numCastArgs) {
      return Collections.emptyMap();
    }
    Map<Element, AnnotatedTypeVariable> typeParameters =
        castTypeParameterDeclarations((AnnotatedDeclaredType) castType);
    Map<Integer, AnnotationMirrorSet> result = new HashMap<>();
    for (int i : covariantIndexes) {
      if (i < 0
          || i >= numCastArgs
          || excludedIndexes.contains(i)
          || genericArgs.get(i).getKind() != TypeKind.TYPEVAR) {
        continue;
      }
      AnnotationMirrorSet tops =
          overwrittenHierarchies((AnnotatedTypeVariable) genericArgs.get(i), typeParameters);
      if (!tops.isEmpty()) {
        result.put(i, tops);
      }
    }
    return result;
  }

  /**
   * Replaces the primary qualifiers of the type arguments of {@code castSuper}, in the hierarchies
   * that {@code fixedHierarchies} gives for their indexes, by those of the corresponding type
   * arguments of {@code exprSuper}, so that {@link TypeHierarchy#isSubtype} does not compare them.
   * See {@link #declarationFixedHierarchies}.
   *
   * @param exprSuper the type of the casted expression, viewed as an instance of the class of
   *     {@code castSuper}
   * @param castSuper a supertype of the type of the cast, or that type itself; this method modifies
   *     its type arguments
   * @param fixedHierarchies the result of {@link #declarationFixedHierarchies}
   */
  private static void adoptDeclarationFixedQualifiers(
      AnnotatedDeclaredType exprSuper,
      AnnotatedDeclaredType castSuper,
      Map<Integer, AnnotationMirrorSet> fixedHierarchies) {
    if (fixedHierarchies.isEmpty()) {
      return;
    }
    List<AnnotatedTypeMirror> exprArgs = exprSuper.getTypeArguments();
    List<AnnotatedTypeMirror> newCastArgs = new ArrayList<>(castSuper.getTypeArguments());
    if (exprArgs.size() != newCastArgs.size()) {
      return;
    }
    for (Map.Entry<Integer, AnnotationMirrorSet> entry : fixedHierarchies.entrySet()) {
      int i = entry.getKey();
      newCastArgs.set(
          i, withPrimaryAnnotationsOf(newCastArgs.get(i), exprArgs.get(i), entry.getValue()));
    }
    castSuper.setTypeArguments(newCastArgs);
  }

  /**
   * Returns a copy of {@code part} whose primary qualifiers in the hierarchies of {@code tops} are
   * those of {@code qualifierSource}. Returns {@code part} itself if either is a wildcard or if
   * {@code tops} is empty, and keeps the qualifier of {@code part} in a hierarchy in which {@code
   * qualifierSource} has no primary qualifier.
   *
   * @param part a type argument, or part of one, of the type of a cast or of the type of the casted
   *     expression
   * @param qualifierSource the corresponding type argument, or part of one, of the other of those
   *     two types
   * @param tops the top qualifiers of the hierarchies in which to use the qualifiers of {@code
   *     qualifierSource}
   * @return a copy of {@code part} with the primary qualifiers of {@code qualifierSource} in the
   *     hierarchies of {@code tops}, or {@code part} itself
   */
  private static AnnotatedTypeMirror withPrimaryAnnotationsOf(
      AnnotatedTypeMirror part, AnnotatedTypeMirror qualifierSource, AnnotationMirrorSet tops) {
    if (tops.isEmpty()
        || part.getKind() == TypeKind.WILDCARD
        || qualifierSource.getKind() == TypeKind.WILDCARD) {
      return part;
    }
    AnnotatedTypeMirror result = part.deepCopy();
    for (AnnotationMirror top : tops) {
      AnnotationMirror newAnno = qualifierSource.getPrimaryAnnotationInHierarchy(top);
      if (newAnno != null) {
        result.replaceAnnotation(newAnno);
      }
    }
    return result;
  }

  /**
   * Replaces the type arguments of {@code castSuper} at {@code indexes} by the corresponding type
   * arguments of {@code exprSuper}.
   *
   * @param exprSuper the type of the casted expression, viewed as an instance of the class of
   *     {@code castSuper}
   * @param castSuper a supertype of the type of the cast, or that type itself; this method modifies
   *     its type arguments
   * @param indexes the indexes of the type arguments to replace; see {@link
   *     #determinedCovariantTypeArgumentIndexes}
   */
  private static void replaceTypeArguments(
      AnnotatedDeclaredType exprSuper, AnnotatedDeclaredType castSuper, Set<Integer> indexes) {
    if (indexes.isEmpty()) {
      return;
    }
    List<AnnotatedTypeMirror> exprArgs = exprSuper.getTypeArguments();
    List<AnnotatedTypeMirror> newCastArgs = new ArrayList<>(castSuper.getTypeArguments());
    for (int i : indexes) {
      newCastArgs.set(i, exprArgs.get(i));
    }
    castSuper.setTypeArguments(newCastArgs);
  }

  /**
   * Returns the indexes of the covariant type arguments of {@code castSuper} that the invariant
   * type arguments determine. {@link #replaceTypeArguments} replaces them by the corresponding type
   * arguments of {@code exprSuper}. The invariant type arguments determine a covariant type
   * argument if they determine (see {@link #invariantlyDeterminedCastTypeParameters}) every type
   * variable that the corresponding type argument of the supertype of the generic class of the cast
   * mentions. A covariant type argument that mentions no type variable, as for {@code interface
   * FixedView extends View<@NonNull String>}, is fixed by the declaration of the class of the cast,
   * so this method returns its index too.
   *
   * <p>A covariant type argument of {@code exprSuper} is only an upper bound on that of the value,
   * but {@link TypeHierarchy#isSubtype} compares the invariant type arguments invariantly, so they
   * determine the type argument of the value at such an index to be that of {@code castSuper}. A
   * comparison of that type argument with the one of {@code exprSuper} would reject a safe cast.
   * For example, for {@code interface Both<T> extends View2<T, T>}, where only the first type
   * parameter of {@code View2} is declared {@link org.checkerframework.framework.qual.Covariant},
   * every {@code Both} that is a {@code View2<@Nullable String, @NonNull String>} is a {@code
   * Both<@NonNull String>}, although {@code @Nullable String} is not a subtype of {@code @NonNull
   * String}.
   *
   * <p>A position within a covariant type argument does not count, because {@link
   * TypeHierarchy#isSubtype} compares no position within a type argument that is replaced. For
   * example, for {@code interface NestedView<T> extends View<@Nullable List<T>>}, the covariant
   * type argument is the only position that determines {@code T}. Likewise, for {@code interface
   * ListEnclosing<T> extends View<List<Outer<T>.Inner>>}, {@link TypeHierarchy#isSubtype} does not
   * compare the type arguments of enclosing types, so only the comparison of the enclosing type
   * arguments within the covariant type argument itself shows that the value has the cast's {@code
   * T}.
   *
   * @param exprSuper the type of the casted expression, viewed as an instance of the class of
   *     {@code castSuper}
   * @param castSuper a supertype of the type of the cast, or that type itself
   * @param castType the innermost component type of the type of a cast
   * @param determinedByOtherBounds the type parameters of the class of {@code castType} that the
   *     invariant type arguments of other expression bounds determine; see {@link
   *     #invariantlyDeterminedByDowncasts}
   * @return the indexes of the covariant type arguments of {@code castSuper} that the invariant
   *     type arguments determine
   */
  private Set<Integer> determinedCovariantTypeArgumentIndexes(
      AnnotatedDeclaredType exprSuper,
      AnnotatedDeclaredType castSuper,
      AnnotatedTypeMirror castType,
      Set<Element> determinedByOtherBounds) {
    DeclaredType genericCastSuper = genericCastTypeAsSuper(castType, exprSuper);
    if (genericCastSuper == null
        || exprSuper.isUnderlyingTypeRaw()
        || castSuper.isUnderlyingTypeRaw()
        || typeHierarchy.getCovariantArgIndexes(castSuper).isEmpty()) {
      return Collections.emptySet();
    }
    Set<Element> determined = new HashSet<>(determinedByOtherBounds);
    determined.addAll(invariantlyDeterminedCastTypeParameters(castType, exprSuper));
    return determinedCovariantTypeArgumentIndexesAtLevel(
        exprSuper, castSuper, genericCastSuper, determined);
  }

  /**
   * Returns the indexes of the covariant type arguments of {@code castLevel} whose corresponding
   * type arguments of {@code genericLevel} mention only type variables in {@code determined}. This
   * implements {@link #determinedCovariantTypeArgumentIndexes} for one level of a type: the type
   * itself or one of its enclosing types. For example, for {@code class Child<T> extends
   * Outer<T>.Member<T>}, where {@code Outer} is covariant and {@code Member} is invariant, the
   * invariant type argument of {@code Member} determines {@code T}, so it also determines the
   * covariant type argument of the enclosing type {@code Outer<T>}.
   *
   * @param exprLevel the type of the casted expression, viewed as an instance of the class of
   *     {@code castSuper}, or the enclosing type of it that corresponds to {@code castLevel}
   * @param castLevel a supertype of the type of the cast, or that type itself, or an enclosing type
   *     of it
   * @param genericLevel the level of the result of {@link #genericCastTypeAsSuper} that corresponds
   *     to {@code castLevel}, or null if it is unknown
   * @param determined the type parameters of the class of the cast that the invariant type
   *     arguments determine
   * @return the indexes of the covariant type arguments of {@code castLevel} that the invariant
   *     type arguments determine
   */
  private Set<Integer> determinedCovariantTypeArgumentIndexesAtLevel(
      AnnotatedDeclaredType exprLevel,
      AnnotatedDeclaredType castLevel,
      @Nullable DeclaredType genericLevel,
      Set<Element> determined) {
    if (genericLevel == null
        || exprLevel.isUnderlyingTypeRaw()
        || castLevel.isUnderlyingTypeRaw()) {
      return Collections.emptySet();
    }
    List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(castLevel);
    if (covariantIndexes.isEmpty()) {
      return Collections.emptySet();
    }
    int numCastArgs = castLevel.getTypeArguments().size();
    List<? extends TypeMirror> genericArgs = genericLevel.getTypeArguments();
    if (exprLevel.getTypeArguments().size() != numCastArgs || genericArgs.size() != numCastArgs) {
      return Collections.emptySet();
    }
    Set<Integer> result = new HashSet<>();
    for (int i : covariantIndexes) {
      if (0 <= i && i < numCastArgs && areTypeVariablesDetermined(genericArgs.get(i), determined)) {
        result.add(i);
      }
    }
    return result;
  }

  /**
   * Returns true if the type arguments of {@code exprSuper}, and of each of its enclosing types,
   * are contained by the corresponding type arguments of {@code castSuper}. Primary qualifiers are
   * not compared. Unlike {@link TypeHierarchy#isSubtype}, this method compares the type arguments
   * of enclosing types, such as the type argument of {@code Outer<T>} in {@code Outer<T>.Inner},
   * including enclosing types that appear within type arguments, as in {@code
   * Shared<Outer<T>.Inner>}.
   *
   * <p>{@code covariantComparison} determines how this method compares a type argument that is
   * declared {@link org.checkerframework.framework.qual.Covariant}. For example, suppose that
   * {@code A<T>} and {@code B<T>} both extend {@code @Covariant(0) View<T>}. {@code View<@NonNull
   * String>} is a subtype of {@code View<@Nullable String>}, but a value of type {@code A<@NonNull
   * String>} is not necessarily a {@code B<@Nullable String>}: if {@code B} has a method {@code
   * set(T)}, then the cast would permit passing null to it.
   *
   * <p>For {@code UPPER_BOUND}, this method does not compare a covariant type argument that the
   * declaration of the class of the cast fixes, as for {@code interface FixedView extends
   * View<@Nullable String>}, or that the invariant type arguments of the same class determine, as
   * for {@code interface Both<T> extends View2<T, T>} and {@code interface BothEnclosing<T> extends
   * View2<CovariantOuter<T>.Inner, T>}: the declaration, or the invariant type arguments that
   * {@link TypeHierarchy#isSubtype} compares, fix the type argument of the value at that index. See
   * {@link #determinedCovariantTypeArgumentIndexes}. Likewise, for {@code UPPER_BOUND}, a part of a
   * covariant type argument that the declaration fixes or determines is compared only by {@link
   * TypeHierarchy#isSubtype}, and a part that corresponds to a covariant type parameter of the
   * class of the cast is compared covariantly. A part that corresponds to a type parameter that
   * another, invariant, position determines (see {@link #collectDeterminedTypeVariables}) is also
   * compared only by {@link TypeHierarchy#isSubtype}. See {@link #partContainsEverySubtype}.
   * Likewise, for {@code UPPER_BOUND}, this method does not compare the primary qualifier of a
   * covariant type argument in a hierarchy in which the declaration fixes it, as for the first type
   * argument of {@code interface W<E> extends V<@NonNull E, E>}; see {@link
   * #declarationFixedHierarchies}.
   *
   * <p>This method compares a fixed type argument of {@code castSuper} by its qualifiers only; see
   * {@link #isSubtypeWithFixedTypeArguments}. If an enclosing type has a fixed type argument, this
   * method conservatively returns false.
   *
   * @param exprSuper the type of the casted expression, viewed as an instance of the class of
   *     {@code castSuper}; its Java type is a subtype of that of {@code castSuper}
   * @param castSuper a supertype of the type of the cast, or that type itself
   * @param castType the innermost component type of the type of a cast, or null if it is unknown;
   *     used only for {@code UPPER_BOUND}
   * @param determinedByOtherBounds the type parameters of the class of {@code castType} that the
   *     invariant type arguments of other expression bounds determine; see {@link
   *     #invariantlyDeterminedByDowncasts}
   * @param covariantComparison how this method compares a covariant type argument
   * @param history the comparisons that {@link #areNestedEnclosingTypeArgumentsCompatible} has made
   *     or is making
   * @return true if the type arguments of {@code exprSuper} and of its enclosing types are
   *     contained by those of {@code castSuper}
   */
  private boolean areTypeArgumentsContained(
      AnnotatedDeclaredType exprSuper,
      AnnotatedDeclaredType castSuper,
      @Nullable AnnotatedTypeMirror castType,
      Set<Element> determinedByOtherBounds,
      CovariantTypeArgumentComparison covariantComparison,
      EnclosingTypeComparisonHistory history) {
    DeclaredType genericCastSuper = null;
    AnnotatedDeclaredType annotatedGenericCastSuper = null;
    List<TypeParameterElement> covariantCastTypeParameters = Collections.emptyList();
    Set<Element> determinedCastTypeParameters = new HashSet<>(determinedByOtherBounds);
    // For UPPER_BOUND, what withDeclarationFixedParts needs to know about the class of the cast.
    DeclarationFixedPartsContext fixedPartsContext = null;
    if (covariantComparison == CovariantTypeArgumentComparison.UPPER_BOUND && castType != null) {
      genericCastSuper = genericCastTypeAsSuper(castType, exprSuper);
      covariantCastTypeParameters = covariantTypeParameters(castType);
      determinedCastTypeParameters.addAll(determinedCastTypeParameters(castType, exprSuper));
      fixedPartsContext =
          declarationFixedPartsContext(castType, exprSuper, determinedByOtherBounds);
      annotatedGenericCastSuper = annotatedGenericCastTypeAsSuper(castType, exprSuper);
      if (annotatedGenericCastSuper != null) {
        collectLowerBoundDeterminedTypeVariables(
            exprSuper,
            castSuper,
            annotatedGenericCastSuper,
            castTypeParameterDeclarations((AnnotatedDeclaredType) castType),
            determinedCastTypeParameters);
      }
      determinedCastTypeParameters.addAll(
          coveringCovariantCastTypeParameters(castType, covariantCastTypeParameters));
    }
    boolean isInnermostLevel = true;
    // genericLevel is the level of genericCastSuper that corresponds to castLevel.
    DeclaredType genericLevel = genericCastSuper;
    // annotatedGenericLevel is the level of annotatedGenericCastSuper that corresponds to
    // castLevel.
    AnnotatedDeclaredType annotatedGenericLevel = annotatedGenericCastSuper;
    for (AnnotatedDeclaredType exprLevel = exprSuper, castLevel = castSuper;
        exprLevel != null && castLevel != null;
        exprLevel = exprLevel.getEnclosingType(), castLevel = castLevel.getEnclosingType(),
            genericLevel =
                genericLevel != null
                        && genericLevel.getEnclosingType().getKind() == TypeKind.DECLARED
                    ? (DeclaredType) genericLevel.getEnclosingType()
                    : null,
            annotatedGenericLevel =
                annotatedGenericLevel == null ? null : annotatedGenericLevel.getEnclosingType(),
            isInnermostLevel = false) {
      if (!isInnermostLevel
          && !types.isSubtype(exprLevel.getUnderlyingType(), castLevel.getUnderlyingType())) {
        // The Java type arguments of the enclosing types differ, so the annotated enclosing types
        // cannot be compared by subtyping.  Conservatively treat them as not contained.
        return false;
      }
      AnnotatedDeclaredType castLevelCopy = castLevel.shallowCopy();
      castLevelCopy.replaceAnnotations(exprLevel.getPrimaryAnnotations());
      // Later iterations of this loop compare the enclosing types, so prevent
      // TypeHierarchy#isSubtype from comparing them here.  It would compare a covariant type
      // argument of an enclosing type even if the invariant type arguments determine it.
      if (exprLevel.getEnclosingType() != null && castLevelCopy.getEnclosingType() != null) {
        castLevelCopy.setEnclosingType(exprLevel.getEnclosingType());
      }
      // For UPPER_BOUND, the indexes of the covariant type arguments that the declaration of the
      // class of the cast fixes or that the invariant type arguments determine.  This method does
      // not compare them.  At an enclosing level, the invariant type arguments of every compared
      // level can determine a covariant type argument:  for `class Child<T> extends
      // Outer<T>.Member<T>`, where Outer is covariant and Member is invariant, the type argument of
      // Member determines that of Outer.
      Set<Integer> determinedIndexes =
          fixedPartsContext == null
              ? Collections.emptySet()
              : determinedCovariantTypeArgumentIndexesAtLevel(
                  exprLevel, castLevelCopy, genericLevel, fixedPartsContext.determined());
      replaceTypeArguments(exprLevel, castLevelCopy, determinedIndexes);
      // For UPPER_BOUND, the hierarchies in which the declaration of the class of the cast fixes
      // the primary qualifier of a covariant type argument.  They apply only to the innermost
      // level.
      Map<Integer, AnnotationMirrorSet> fixedHierarchies =
          covariantComparison == CovariantTypeArgumentComparison.UPPER_BOUND
                  && castType != null
                  && isInnermostLevel
              ? declarationFixedHierarchies(exprLevel, castLevelCopy, castType, determinedIndexes)
              : Collections.emptyMap();
      adoptDeclarationFixedQualifiers(exprLevel, castLevelCopy, fixedHierarchies);
      // For UPPER_BOUND, as in withDeterminedCovariantTypeArgumentsOf, the subtype test does not
      // compare the parts of a covariant type argument that the declaration of the class of the
      // cast fixes or that the invariant type arguments determine, at this level or at an
      // enclosing level.  For example, for `class Child<T, U> extends Outer<View2<@NonNull String,
      // U>>.Member<T>`, the first type argument of View2 is fixed.  The loops below use the
      // original type arguments of castLevel.
      Map<Integer, AnnotatedTypeMirror> fixedPartArgs =
          fixedPartsContext == null
              ? Collections.emptyMap()
              : typeArgumentsWithDeclarationFixedPartsOf(
                  exprLevel,
                  castLevelCopy,
                  genericLevel,
                  annotatedGenericLevel,
                  fixedPartsContext,
                  determinedIndexes);
      AnnotatedDeclaredType castLevelForSubtypeTest = castLevelCopy;
      if (!fixedPartArgs.isEmpty()) {
        castLevelForSubtypeTest = castLevelCopy.shallowCopy();
        List<AnnotatedTypeMirror> newArgs =
            new ArrayList<>(castLevelForSubtypeTest.getTypeArguments());
        for (Map.Entry<Integer, AnnotatedTypeMirror> entry : fixedPartArgs.entrySet()) {
          newArgs.set(entry.getKey(), entry.getValue());
        }
        castLevelForSubtypeTest.setTypeArguments(newArgs);
      }
      if (!isSubtypeWithFixedTypeArguments(exprLevel, castLevelForSubtypeTest)) {
        return false;
      }
      if (exprLevel.isUnderlyingTypeRaw() || castLevel.isUnderlyingTypeRaw()) {
        continue;
      }
      List<AnnotatedTypeMirror> exprArgs = exprLevel.getTypeArguments();
      List<AnnotatedTypeMirror> castArgs = castLevel.getTypeArguments();
      if (exprArgs.size() != castArgs.size()) {
        continue;
      }
      if (TypesUtils.isClass(castLevel.getUnderlyingType())) {
        // TypeHierarchy#isSubtype ignores the type arguments of Class, whose qualifiers never
        // matter.
        continue;
      }
      List<Integer> covariantArgIndexes = typeHierarchy.getCovariantArgIndexes(castLevel);
      // isSubtypeWithFixedTypeArguments compared the qualifiers of these type arguments.  Their
      // Java types are unrelated to those of exprArgs, so the loops below cannot compare them.
      Set<Integer> fixedIndexes = fixedTypeArgumentIndexes(exprLevel, castLevel);
      // TypeHierarchy#isSubtype does not compare the type arguments of enclosing types within
      // type arguments, such as that of Outer<T> in Shared<Outer<T>.Inner>.  For COVARIANT, a
      // covariant type argument of exprLevel need only be a subtype of that of castLevel.  So need,
      // for UPPER_BOUND, a covariant type argument whose type variables are covariant type
      // parameters of the class of the
      // cast at widening positions, as T is in `@Covariant(0) interface ReadView<T> extends
      // View<T>` and in `@Covariant(0) interface ReadView<T> extends View<Outer<T>.Inner>`.
      // partContainsEverySubtype also compares the latter covariantly.
      List<? extends TypeMirror> genericArgs =
          genericLevel == null ? null : genericLevel.getTypeArguments();
      List<AnnotatedTypeMirror> annotatedGenericArgs =
          correspondingTypeArguments(annotatedGenericLevel, exprArgs.size());
      for (int i = 0; i < exprArgs.size(); i++) {
        if (determinedIndexes.contains(i)) {
          // The value's type argument is the cast's type argument, as for `interface
          // BothEnclosing<T> extends View2<CovariantOuter<T>.Inner, T>`, so the expression's type
          // argument, which is only an upper bound on it, need not be compared with it.
          continue;
        }
        if (fixedIndexes.contains(i)) {
          continue;
        }
        boolean isSubtypeTest =
            covariantArgIndexes.contains(i)
                && (covariantComparison == CovariantTypeArgumentComparison.COVARIANT
                    || (covariantComparison == CovariantTypeArgumentComparison.UPPER_BOUND
                        && isWidenedByCovariantCastTypeParameters(
                            genericLevel, i, covariantCastTypeParameters)));
        AnnotatedTypeMirror exprArg = exprArgs.get(i);
        if (fixedPartsContext != null
            && covariantArgIndexes.contains(i)
            && genericArgs != null
            && i < genericArgs.size()) {
          // Every value of the class of the cast has the parts of this type argument that the
          // declaration fixes, as O.A is in `interface Child<T> extends V<O<@NonNull String,
          // T>.I>`, so compare only the other parts, such as O.B.  The expression's covariant type
          // argument is only an upper bound on the value's.
          exprArg =
              withDeclarationFixedParts(
                  exprArg,
                  castArgs.get(i),
                  genericArgs.get(i),
                  annotatedGenericArgs == null ? null : annotatedGenericArgs.get(i),
                  fixedPartsContext);
        }
        if (!areNestedEnclosingTypeArgumentsCompatible(
            exprArg, castArgs.get(i), isSubtypeTest, history)) {
          return false;
        }
      }
      if (covariantComparison == CovariantTypeArgumentComparison.COVARIANT) {
        continue;
      }
      // TypeHierarchy#isSubtype compared the invariant type arguments invariantly.
      for (int i : covariantArgIndexes) {
        if (i < 0 || i >= castArgs.size()) {
          // A negative index refers to no type argument, so TypeHierarchy#isSubtype compared none
          // covariantly.
          continue;
        }
        if (determinedIndexes.contains(i) || fixedIndexes.contains(i)) {
          continue;
        }
        AnnotatedTypeMirror exprArg = exprArgs.get(i);
        AnnotatedTypeMirror castArg = castArgs.get(i);
        if (covariantComparison == CovariantTypeArgumentComparison.UPPER_BOUND
            ? !containsEverySubtype(
                exprArg,
                castArg,
                genericArgs != null && i < genericArgs.size() ? genericArgs.get(i) : null,
                covariantCastTypeParameters,
                determinedCastTypeParameters,
                fixedHierarchies.getOrDefault(i, AnnotationMirrorSet.emptySet()))
            : !isContainedInvariantly(exprArg, castArg)) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * Returns {@code exprPart}, with each part that {@code genericPart} fixes replaced by the
   * corresponding part of {@code castPart}. A part of {@code genericPart} that mentions no type
   * variable is fixed by the declaration of the class of the cast: every value of the class has
   * that part. For example, if {@code exprPart} is {@code O<@Nullable String, @NonNull String>.I},
   * {@code castPart} is {@code O<@NonNull String, @NonNull String>.I}, and {@code genericPart} is
   * {@code O<@NonNull String, T>.I}, then the result is {@code O<@NonNull String, @NonNull
   * String>.I}. This method examines the type arguments of declared types, including those of their
   * enclosing types, and the component types of arrays. It does not modify its arguments.
   *
   * <p>A part of {@code genericPart} whose type variables the invariant type arguments determine
   * (see {@code context}) is fixed too: every value of the class of the cast has the cast's part
   * there. For example, for {@code class Child<T, U> extends Outer<View2<T, U>>.Member<T>}, the
   * invariant type argument of {@code Member} determines {@code T}, so the first type argument of
   * {@code View2} is fixed, but the second is not.
   *
   * <p>A use of a type variable that the declaration annotates, such as {@code @NonNull T} in
   * {@code class Child<T> extends View<View2<@NonNull T, T>>}, fixes the primary qualifier of the
   * part in that hierarchy, so the result has the primary qualifier of {@code castPart} there. The
   * other qualifiers and the type arguments of the part are not fixed.
   *
   * @param exprPart a covariant type argument of the type of the casted expression, or a part of
   *     one
   * @param castPart the corresponding type argument, or part of one, of the type of the cast
   * @param genericPart the corresponding type argument, or part of one, of the result of {@link
   *     #genericCastTypeAsSuper}
   * @param annotatedGenericPart the corresponding type argument, or part of one, of the result of
   *     {@link #annotatedGenericCastTypeAsSuper}, or null if it is unknown. Unlike {@code
   *     genericPart}, it keeps the qualifiers that the declarations of indirect supertypes write on
   *     uses of type variables.
   * @param context what this method needs to know about the class of the cast
   * @return {@code exprPart}, with each part that {@code genericPart} fixes replaced by the
   *     corresponding part of {@code castPart}
   */
  @SuppressWarnings("interning:not.interned") // is the result the argument itself?
  private AnnotatedTypeMirror withDeclarationFixedParts(
      AnnotatedTypeMirror exprPart,
      AnnotatedTypeMirror castPart,
      TypeMirror genericPart,
      @Nullable AnnotatedTypeMirror annotatedGenericPart,
      DeclarationFixedPartsContext context) {
    if (exprPart.getKind() != castPart.getKind()
        || !types.isSameType(
            types.erasure(exprPart.getUnderlyingType()),
            types.erasure(castPart.getUnderlyingType()))) {
      return exprPart;
    }
    // A part that mentions no type variable is fixed by the declaration, and so is a part whose
    // type variables are all determined.
    if (areTypeVariablesDetermined(genericPart, context.determined())) {
      return castPart;
    }
    if (genericPart.getKind() == TypeKind.TYPEVAR) {
      AnnotationMirrorSet fixed = annotatedHierarchies(genericPart);
      if (annotatedGenericPart instanceof AnnotatedTypeVariable use
          && use.getUnderlyingType().asElement().equals(((TypeVariable) genericPart).asElement())) {
        fixed.addAll(overwrittenHierarchies(use, context.typeParameters()));
      }
      // withPrimaryAnnotationsOf returns exprPart itself if `fixed` is empty.
      return withPrimaryAnnotationsOf(exprPart, castPart, fixed);
    }
    switch (exprPart.getKind()) {
      case ARRAY -> {
        if (genericPart.getKind() != TypeKind.ARRAY) {
          return exprPart;
        }
        AnnotatedArrayType exprArray = (AnnotatedArrayType) exprPart;
        AnnotatedTypeMirror exprComponent = exprArray.getComponentType();
        AnnotatedTypeMirror newComponent =
            withDeclarationFixedParts(
                exprComponent,
                ((AnnotatedArrayType) castPart).getComponentType(),
                ((ArrayType) genericPart).getComponentType(),
                annotatedGenericPart instanceof AnnotatedArrayType annotatedGenericArray
                    ? annotatedGenericArray.getComponentType()
                    : null,
                context);
        if (newComponent == exprComponent) {
          return exprPart;
        }
        AnnotatedArrayType result = exprArray.shallowCopy();
        result.setComponentType(newComponent);
        return result;
      }
      case DECLARED -> {
        if (genericPart.getKind() != TypeKind.DECLARED) {
          return exprPart;
        }
        AnnotatedDeclaredType exprDeclared = (AnnotatedDeclaredType) exprPart;
        AnnotatedDeclaredType castDeclared = (AnnotatedDeclaredType) castPart;
        DeclaredType genericDeclared = (DeclaredType) genericPart;
        if (exprDeclared.isUnderlyingTypeRaw() || castDeclared.isUnderlyingTypeRaw()) {
          return exprPart;
        }
        boolean changed = false;
        List<AnnotatedTypeMirror> exprArgs = exprDeclared.getTypeArguments();
        List<AnnotatedTypeMirror> castArgs = castDeclared.getTypeArguments();
        List<? extends TypeMirror> genericArgs = genericDeclared.getTypeArguments();
        List<AnnotatedTypeMirror> newArgs = new ArrayList<>(exprArgs);
        AnnotatedDeclaredType annotatedGenericDeclared =
            annotatedGenericPart instanceof AnnotatedDeclaredType annotatedDeclared
                ? annotatedDeclared
                : null;
        if (exprArgs.size() == castArgs.size() && exprArgs.size() == genericArgs.size()) {
          List<AnnotatedTypeMirror> annotatedGenericArgs =
              correspondingTypeArguments(annotatedGenericDeclared, genericArgs.size());
          for (int i = 0; i < exprArgs.size(); i++) {
            AnnotatedTypeMirror newArg =
                withDeclarationFixedParts(
                    exprArgs.get(i),
                    castArgs.get(i),
                    genericArgs.get(i),
                    annotatedGenericArgs == null ? null : annotatedGenericArgs.get(i),
                    context);
            if (newArg != exprArgs.get(i)) {
              newArgs.set(i, newArg);
              changed = true;
            }
          }
        }
        AnnotatedDeclaredType exprEnclosing = exprDeclared.getEnclosingType();
        AnnotatedDeclaredType castEnclosing = castDeclared.getEnclosingType();
        AnnotatedDeclaredType newEnclosing = exprEnclosing;
        if (exprEnclosing != null
            && castEnclosing != null
            && genericDeclared.getEnclosingType().getKind() == TypeKind.DECLARED) {
          newEnclosing =
              (AnnotatedDeclaredType)
                  withDeclarationFixedParts(
                      exprEnclosing,
                      castEnclosing,
                      genericDeclared.getEnclosingType(),
                      annotatedGenericDeclared == null
                          ? null
                          : annotatedGenericDeclared.getEnclosingType(),
                      context);
          changed |= newEnclosing != exprEnclosing;
        }
        if (!changed) {
          return exprPart;
        }
        AnnotatedDeclaredType result = exprDeclared.shallowCopy();
        result.setTypeArguments(newArgs);
        result.setEnclosingType(newEnclosing);
        return result;
      }
      default -> {
        return exprPart;
      }
    }
  }

  /**
   * The comparisons that {@link #areNestedEnclosingTypeArgumentsCompatible} has made or is making.
   * A type can be cyclic: for example, the type argument of the raw type {@code Raw}, where {@code
   * class Raw<T extends Raw>}, is a wildcard whose bound is {@code Raw} again. A cycle can also
   * pass through the type argument of an enclosing type, as for {@code class RawEnclosing<T extends
   * Outer<RawEnclosing>.Inner>}, so one history spans all the comparisons of one cast, including
   * those that {@link #areTypeArgumentsContained} makes for enclosing types. Types are compared by
   * reference equality.
   */
  private static class EnclosingTypeComparisonHistory {
    /**
     * Maps each {@code sub} that has been compared with {@code isSubtypeTest} true to the set of
     * its {@code sup}s.
     */
    private final IdentityHashMap<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> subtypeTests =
        new IdentityHashMap<>();

    /**
     * Maps each {@code sub} that has been compared with {@code isSubtypeTest} false to the set of
     * its {@code sup}s.
     */
    private final IdentityHashMap<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> sameTypeTests =
        new IdentityHashMap<>();

    /** Creates an empty history. */
    EnclosingTypeComparisonHistory() {}

    /**
     * Records the comparison of {@code sub} with {@code sup}.
     *
     * @param sub a type
     * @param sup the type that {@code sub} is compared with
     * @param isSubtypeTest the {@code isSubtypeTest} argument of the comparison
     * @return true if this history did not already contain the comparison
     */
    boolean add(AnnotatedTypeMirror sub, AnnotatedTypeMirror sup, boolean isSubtypeTest) {
      return (isSubtypeTest ? subtypeTests : sameTypeTests)
          .computeIfAbsent(sub, k -> Collections.newSetFromMap(new IdentityHashMap<>()))
          .add(sup);
    }
  }

  /**
   * Returns true if the type arguments of the enclosing types that appear within {@code sub} are
   * compatible with the corresponding ones within {@code sup}, ignoring primary qualifiers. If
   * {@code isSubtypeTest} is false, then {@code sub} and {@code sup} are corresponding type
   * arguments, and the type arguments of their enclosing types must be the same. For example, for
   * {@code Outer<@Nullable String>.Inner} and {@code Outer<@NonNull String>.Inner}, the result is
   * false. {@link TypeHierarchy#isSubtype} does not compare these type arguments.
   *
   * <p>If {@code isSubtypeTest} is true, then {@code sub} is a subtype of {@code sup} (rather than
   * a type argument contained by {@code sup}), as when {@code sup} is a bound of a wildcard; then
   * the enclosing type of {@code sub} must be contained by (rather than the same as) the enclosing
   * type of {@code sup}, and if {@code sub} is a type variable, its upper bound is compared. For
   * example, {@code Outer<String>.Inner} is a subtype of {@code Outer<?>.Inner}. If {@code sub} is
   * an intersection, then some bound of it must be compatible with {@code sup}. If {@code sup} is a
   * captured type variable, then {@code sub} is compared with its lower bound. A covariant type
   * argument within {@code sub} is compared with a subtype test as well.
   *
   * <p>As {@link TypeHierarchy#isSubtype} does, this method ignores the type arguments of {@code
   * java.lang.Class}. It also ignores the type arguments of a raw type, which are unknown.
   *
   * <p>Only the parts of {@code sub} and {@code sup} that have the same structure are examined;
   * {@link TypeHierarchy#isSubtype} compares the others. As an exception, if {@code sup} is a
   * wildcard and {@code sub} is not, then this method compares {@code sub} with each bound of the
   * wildcard (only with the upper bound if {@code isSubtypeTest} is true, because then {@code sub}
   * can be widened to the upper bound), viewing a declared type as an instance of the class of the
   * declared type that it is compared with.
   *
   * <p>This method does not compare a pair of types that {@code history} contains. It treats such a
   * pair as compatible, because the result for the pair is determined by the parts of the pair that
   * it compares elsewhere.
   *
   * @param sub a type argument of the type of the casted expression, or a part of one
   * @param sup the corresponding type argument of the type of the cast, or a part of one
   * @param isSubtypeTest true if this method tests that the enclosing types within {@code sub} are
   *     contained by those within {@code sup}, rather than that they are the same
   * @param history the comparisons that this method has made or is making
   * @return true if the type arguments of the enclosing types within {@code sub} are compatible
   *     with those within {@code sup}
   */
  private boolean areNestedEnclosingTypeArgumentsCompatible(
      AnnotatedTypeMirror sub,
      AnnotatedTypeMirror sup,
      boolean isSubtypeTest,
      EnclosingTypeComparisonHistory history) {
    if (!history.add(sub, sup, isSubtypeTest)) {
      return true;
    }
    AnnotatedTypeMirror exprArg = sub;
    AnnotatedTypeMirror castArg = sup;
    if (isSubtypeTest) {
      // A type is a subtype of a captured type variable only if it is a subtype of the lower bound
      // of the captured type variable, as for the lower bound `Outer<@Nullable String>.Inner` of
      // the wildcard in a cast from `List<? super Outer<@NonNull String>.Inner>`, whose type
      // argument is captured, to `List<? super Outer<@Nullable String>.Inner>`.
      Set<TypeMirror> visitedCapturedTypeVars = new HashSet<>();
      while (castArg.getKind() == TypeKind.TYPEVAR
          && TypesUtils.isCapturedTypeVariable(castArg.getUnderlyingType())
          && !(exprArg.getKind() == TypeKind.TYPEVAR
              && types.isSameType(exprArg.getUnderlyingType(), castArg.getUnderlyingType()))
          && visitedCapturedTypeVars.add(castArg.getUnderlyingType())) {
        castArg = ((AnnotatedTypeVariable) castArg).getLowerBound();
      }
    }
    if (isSubtypeTest && castArg.getKind() != TypeKind.TYPEVAR) {
      // A type variable is a subtype of castArg only if its upper bound is.  Java forbids cyclic
      // type variable bounds, but guard against a cycle anyway.
      Set<TypeMirror> visitedTypeVars = new HashSet<>();
      while (exprArg.getKind() == TypeKind.TYPEVAR
          && visitedTypeVars.add(exprArg.getUnderlyingType())) {
        exprArg = ((AnnotatedTypeVariable) exprArg).getUpperBound();
      }
      if (exprArg.getKind() == TypeKind.INTERSECTION
          && castArg.getKind() != TypeKind.INTERSECTION
          && castArg.getKind() != TypeKind.WILDCARD) {
        // The value has the type of every bound, so it suffices that one bound whose Java type is
        // a subtype of that of castArg is compatible with castArg, as for T extends
        // Outer<String>.Inner & Runnable and Outer<String>.Inner.
        TypeMirror castErasure = types.erasure(castArg.getUnderlyingType());
        boolean hasSubtypeBound = false;
        for (AnnotatedTypeMirror bound : ((AnnotatedIntersectionType) exprArg).getBounds()) {
          if (types.isSubtype(types.erasure(bound.getUnderlyingType()), castErasure)) {
            if (areNestedEnclosingTypeArgumentsCompatible(bound, castArg, true, history)) {
              return true;
            }
            hasSubtypeBound = true;
          }
        }
        return !hasSubtypeBound;
      }
    }
    if (exprArg.getKind() != castArg.getKind()) {
      if (castArg.getKind() == TypeKind.WILDCARD) {
        // The wildcard contains exprArg, so exprArg lies between the bounds of the wildcard, as
        // `Outer<String>.Inner` does for `? extends Outer<?>.Inner`.
        AnnotatedWildcardType castWildcard = (AnnotatedWildcardType) castArg;
        if (!areNestedEnclosingTypeArgumentsCompatible(
            exprArg, castWildcard.getExtendsBound(), true, history)) {
          return false;
        }
        // If isSubtypeTest is true, then exprArg and castArg are covariant type arguments, and
        // exprArg can be widened to the upper bound of the wildcard, which contains it whatever
        // the lower bound is; TypeHierarchy#isSubtype likewise ignores the lower bound.  For
        // example, if View is covariant, then `View<CovariantOuter<@NonNull String>.Inner>` is a
        // subtype of `View<? super CovariantOuter<@Nullable String>.Inner>`.
        return isSubtypeTest
            || areNestedEnclosingTypeArgumentsCompatible(
                castWildcard.getSuperBound(), exprArg, true, history);
      }
      return true;
    }
    switch (exprArg.getKind()) {
      case DECLARED -> {
        AnnotatedDeclaredType exprDeclared = (AnnotatedDeclaredType) exprArg;
        AnnotatedDeclaredType castDeclared = (AnnotatedDeclaredType) castArg;
        if (exprDeclared.isUnderlyingTypeRaw() || castDeclared.isUnderlyingTypeRaw()) {
          // The type arguments of a raw type are unknown, as areTypeArgumentsContained also
          // assumes.  Furthermore, the comparison might not terminate:  for `class Raw<T extends
          // Raw>` and `class Child<T extends Child> extends Raw<T>`, viewing the raw `Child` as an
          // instance of `Raw` yields a fresh copy of the bound `Child` as its type argument, so
          // `history` would not detect the repeated comparison of `Child` with `Raw`.
          return true;
        }
        TypeMirror exprErasure = types.erasure(exprDeclared.getUnderlyingType());
        TypeMirror castErasure = types.erasure(castDeclared.getUnderlyingType());
        if (!types.isSameType(exprErasure, castErasure)) {
          // One is a bound of a wildcard, which can be a supertype, as `List<Outer<T>.Inner>` is
          // of `ArrayList<Outer<T>.Inner>`.  Compare the corresponding type arguments.
          if (types.isSubtype(exprErasure, castErasure)) {
            exprDeclared = AnnotatedTypes.castedAsSuper(atypeFactory, exprDeclared, castDeclared);
          } else if (types.isSubtype(castErasure, exprErasure)) {
            castDeclared = AnnotatedTypes.castedAsSuper(atypeFactory, castDeclared, exprDeclared);
          } else {
            return true;
          }
        }
        AnnotatedDeclaredType exprEnclosing = exprDeclared.getEnclosingType();
        AnnotatedDeclaredType castEnclosing = castDeclared.getEnclosingType();
        if (exprEnclosing != null && castEnclosing != null && isSubtypeTest) {
          if (!types.isSubtype(
              exprEnclosing.getUnderlyingType(), castEnclosing.getUnderlyingType())) {
            // The annotated enclosing types cannot be compared by subtyping.  Conservatively
            // treat them as incompatible.
            return false;
          }
          if (!areTypeArgumentsContained(
              exprEnclosing,
              castEnclosing,
              null,
              Collections.emptySet(),
              CovariantTypeArgumentComparison.COVARIANT,
              history)) {
            return false;
          }
        } else if (exprEnclosing != null && castEnclosing != null) {
          if (!types.isSameType(
              exprEnclosing.getUnderlyingType(), castEnclosing.getUnderlyingType())) {
            // The annotated enclosing types cannot be compared by subtyping.  Conservatively
            // treat them as different.
            return false;
          }
          // areTypeArgumentsContained examines the enclosing types of the enclosing types.
          if (!areTypeArgumentsContained(
                  exprEnclosing,
                  castEnclosing,
                  null,
                  Collections.emptySet(),
                  CovariantTypeArgumentComparison.INVARIANT,
                  history)
              || !areTypeArgumentsContained(
                  castEnclosing,
                  exprEnclosing,
                  null,
                  Collections.emptySet(),
                  CovariantTypeArgumentComparison.INVARIANT,
                  history)) {
            return false;
          }
        }
        if (TypesUtils.isClass(castDeclared.getUnderlyingType())) {
          // TypeHierarchy#isSubtype ignores the type arguments of Class, whose qualifiers never
          // matter.
          return true;
        }
        List<AnnotatedTypeMirror> exprArgs = exprDeclared.getTypeArguments();
        List<AnnotatedTypeMirror> castArgs = castDeclared.getTypeArguments();
        if (exprArgs.size() == castArgs.size()) {
          // In a subtype test, a covariant type argument of sub need only be a subtype of that of
          // sup.
          List<Integer> covariantArgIndexes =
              isSubtypeTest
                  ? typeHierarchy.getCovariantArgIndexes(castDeclared)
                  : Collections.emptyList();
          for (int i = 0; i < exprArgs.size(); i++) {
            AnnotatedTypeMirror exprTypeArg = exprArgs.get(i);
            AnnotatedTypeMirror castTypeArg = castArgs.get(i);
            if (!isSubtypeTest
                && exprTypeArg.getKind() == TypeKind.WILDCARD
                && castTypeArg.getKind() == TypeKind.WILDCARD) {
              // exprDeclared and castDeclared must be the same type, so the bounds of their
              // wildcard type arguments must be the same, as for List<? extends Outer<T>.Inner>
              // within the invariant type argument of Cell<List<? extends Outer<T>.Inner>>.
              // The WILDCARD case below would compare the bounds as subtypes.
              AnnotatedWildcardType exprWildcard = (AnnotatedWildcardType) exprTypeArg;
              AnnotatedWildcardType castWildcard = (AnnotatedWildcardType) castTypeArg;
              if (!areNestedEnclosingTypeArgumentsCompatible(
                      exprWildcard.getExtendsBound(),
                      castWildcard.getExtendsBound(),
                      false,
                      history)
                  || !areNestedEnclosingTypeArgumentsCompatible(
                      exprWildcard.getSuperBound(), castWildcard.getSuperBound(), false, history)) {
                return false;
              }
            } else if (!areNestedEnclosingTypeArgumentsCompatible(
                exprTypeArg, castTypeArg, covariantArgIndexes.contains(i), history)) {
              return false;
            }
          }
        }
        return true;
      }
      case WILDCARD -> {
        AnnotatedWildcardType exprWildcard = (AnnotatedWildcardType) exprArg;
        AnnotatedWildcardType castWildcard = (AnnotatedWildcardType) castArg;
        // The cast wildcard contains the expression wildcard if the bounds of the expression
        // wildcard lie within those of the cast wildcard.  If isSubtypeTest is true, then the
        // wildcards are covariant type arguments, and only the upper bounds are compared, as in
        // the case above in which only castArg is a wildcard.
        return areNestedEnclosingTypeArgumentsCompatible(
                exprWildcard.getExtendsBound(), castWildcard.getExtendsBound(), true, history)
            && (isSubtypeTest
                || areNestedEnclosingTypeArgumentsCompatible(
                    castWildcard.getSuperBound(), exprWildcard.getSuperBound(), true, history));
      }
      case ARRAY -> {
        // Array types are covariant, so a subtype test remains a subtype test.
        return areNestedEnclosingTypeArgumentsCompatible(
            ((AnnotatedArrayType) exprArg).getComponentType(),
            ((AnnotatedArrayType) castArg).getComponentType(),
            isSubtypeTest,
            history);
      }
      default -> {
        return true;
      }
    }
  }

  /**
   * Returns the covariant type parameters of the class of {@code castType}, and of the classes of
   * its enclosing types, whose type argument in {@code castType} is not a wildcard and has no
   * proper supertype (see {@link #hasNoProperSupertype}). Whatever the type argument of a value of
   * the class of the cast is at such a type parameter, it is a subtype of the type argument of
   * {@code castType}, so covariance makes the value an instance of {@code castType} there. The type
   * parameter therefore need not be determined. For example, for {@code @Covariant(0) interface
   * ReadOnly<T> extends View<CovList<? super T>>}, every {@code ReadOnly} is a {@code
   * ReadOnly<@Tainted String>}.
   *
   * @param castType the innermost component type of the type of a cast
   * @param covariantCastTypeParameters the result of {@link #covariantTypeParameters} for {@code
   *     castType}
   * @return the covariant type parameters of the class of {@code castType}, and of the classes of
   *     its enclosing types, whose type argument has no proper supertype
   */
  private Set<Element> coveringCovariantCastTypeParameters(
      AnnotatedTypeMirror castType, List<TypeParameterElement> covariantCastTypeParameters) {
    if (covariantCastTypeParameters.isEmpty() || castType.getKind() != TypeKind.DECLARED) {
      return Collections.emptySet();
    }
    Set<Element> result = new HashSet<>();
    for (AnnotatedDeclaredType level = (AnnotatedDeclaredType) castType;
        level != null;
        level = level.getEnclosingType()) {
      List<? extends TypeParameterElement> typeParameters =
          ((TypeElement) level.getUnderlyingType().asElement()).getTypeParameters();
      List<AnnotatedTypeMirror> typeArgs = level.getTypeArguments();
      if (level.isUnderlyingTypeRaw() || typeArgs.size() != typeParameters.size()) {
        continue;
      }
      for (int i = 0; i < typeArgs.size(); i++) {
        TypeParameterElement typeParameter = typeParameters.get(i);
        AnnotatedTypeMirror typeArg = typeArgs.get(i);
        if (covariantCastTypeParameters.contains(typeParameter)
            && typeArg.getKind() != TypeKind.WILDCARD
            && hasNoProperSupertype(typeArg)) {
          result.add(typeParameter);
        }
      }
    }
    return result;
  }

  /**
   * Adds to {@code result} the element of each type parameter of the class of the cast that a
   * wildcard's lower bound determines. A value whose type is the type {@code exprPart} of the
   * casted expression and whose class is that of the cast has, at a position of {@code genericPart}
   * that is the lower bound of a wildcard at an invariant type argument, a type that is a supertype
   * of the corresponding lower bound of {@code exprPart}. For example, for {@code interface W<E>
   * extends View<List<? super E>>}, where only the type parameter of {@code View} is declared
   * {@link org.checkerframework.framework.qual.Covariant}, a value of type {@code View<List<?
   * super @Tainted String>>} that is a {@code W} has a type argument {@code E} that is a supertype
   * of {@code @Tainted String}. If that lower bound has no proper supertype within the declared
   * upper bound of the type parameter (see {@link #hasNoProperSupertypeWithin}), it is the type
   * argument of the value, so it determines the type parameter if the corresponding lower bound of
   * {@code castPart} is the same type. For example, if the type parameter is declared {@code E
   * extends @Untainted Object}, then the lower bound {@code @Untainted String} determines it.
   *
   * <p>This method follows only the positions whose types {@link TypeHierarchy#isSubtype} relates
   * by subtyping in the same direction: covariant type arguments, upper bounds of wildcards, and
   * array components, but not the lower bound of a wildcard, within which the direction is
   * reversed. It does not follow an invariant type argument that is not a wildcard, or an array
   * component if array components are invariant: {@link TypeHierarchy#isSubtype} compares such a
   * position by structural equality, which compares a wildcard within it only by its captured
   * erasure, so it does not compare the lower bound. It does not use the lower bound of a wildcard
   * at a covariant type argument, which {@link TypeHierarchy#isSubtype} compares only with the
   * upper bound of the wildcard that contains it. As {@link #collectDeterminedTypeVariables} does,
   * it ignores a use of a type variable whose primary qualifiers differ from those of its
   * declaration, such as {@code ? super @Tainted E}, which does not determine the qualifiers of the
   * type argument; the type arguments of {@code java.lang.Class}; and the type arguments of an
   * enclosing type.
   *
   * @param exprPart the type of the casted expression, viewed as an instance of the class of {@code
   *     castSuper}, or a part of it
   * @param castPart the corresponding part of the type of the cast viewed as an instance of that
   *     class
   * @param genericPart the corresponding part of the result of {@link
   *     #annotatedGenericCastTypeAsSuper}
   * @param typeParameters the declarations of the type parameters of the class of the cast; see
   *     {@link #castTypeParameterDeclarations}
   * @param result the set to which to add the elements of the type parameters that a lower bound
   *     determines
   */
  private void collectLowerBoundDeterminedTypeVariables(
      AnnotatedTypeMirror exprPart,
      AnnotatedTypeMirror castPart,
      AnnotatedTypeMirror genericPart,
      Map<Element, AnnotatedTypeVariable> typeParameters,
      Set<Element> result) {
    if (exprPart.getKind() != genericPart.getKind()
        || castPart.getKind() != genericPart.getKind()) {
      return;
    }
    switch (genericPart.getKind()) {
      case ARRAY -> {
        // With invariant array components, TypeHierarchy#isSubtype compares the components by
        // structural equality, which does not compare the lower bound of a wildcard within them.
        if (!typeHierarchy.hasInvariantArrayComponents()) {
          collectLowerBoundDeterminedTypeVariables(
              ((AnnotatedArrayType) exprPart).getComponentType(),
              ((AnnotatedArrayType) castPart).getComponentType(),
              ((AnnotatedArrayType) genericPart).getComponentType(),
              typeParameters,
              result);
        }
      }
      case DECLARED -> {
        AnnotatedDeclaredType exprDeclared = (AnnotatedDeclaredType) exprPart;
        AnnotatedDeclaredType castDeclared = (AnnotatedDeclaredType) castPart;
        AnnotatedDeclaredType genericDeclared = (AnnotatedDeclaredType) genericPart;
        TypeMirror genericErasure = types.erasure(genericDeclared.getUnderlyingType());
        if (exprDeclared.isUnderlyingTypeRaw()
            || castDeclared.isUnderlyingTypeRaw()
            || genericDeclared.isUnderlyingTypeRaw()
            || TypesUtils.isClass(genericDeclared.getUnderlyingType())
            || !types.isSameType(types.erasure(exprDeclared.getUnderlyingType()), genericErasure)
            || !types.isSameType(types.erasure(castDeclared.getUnderlyingType()), genericErasure)) {
          return;
        }
        List<AnnotatedTypeMirror> exprArgs = exprDeclared.getTypeArguments();
        List<AnnotatedTypeMirror> castArgs = castDeclared.getTypeArguments();
        List<AnnotatedTypeMirror> genericArgs = genericDeclared.getTypeArguments();
        if (exprArgs.size() != genericArgs.size() || castArgs.size() != genericArgs.size()) {
          return;
        }
        List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(genericDeclared);
        for (int i = 0; i < genericArgs.size(); i++) {
          AnnotatedTypeMirror genericArg = genericArgs.get(i);
          AnnotatedTypeMirror exprArg = exprArgs.get(i);
          AnnotatedTypeMirror castArg = castArgs.get(i);
          if (genericArg.getKind() != TypeKind.WILDCARD) {
            // TypeHierarchy#isSubtype compares an invariant type argument that is not a wildcard by
            // structural equality, which compares a wildcard within it only by its captured
            // erasure, not by its lower bound.  So only a covariant one is followed.
            if (covariantIndexes.contains(i)) {
              collectLowerBoundDeterminedTypeVariables(
                  exprArg, castArg, genericArg, typeParameters, result);
            }
            continue;
          }
          if (exprArg.getKind() != TypeKind.WILDCARD || castArg.getKind() != TypeKind.WILDCARD) {
            continue;
          }
          AnnotatedWildcardType genericWildcard = (AnnotatedWildcardType) genericArg;
          AnnotatedWildcardType exprWildcard = (AnnotatedWildcardType) exprArg;
          AnnotatedWildcardType castWildcard = (AnnotatedWildcardType) castArg;
          if (genericWildcard.getUnderlyingType().getSuperBound() == null) {
            collectLowerBoundDeterminedTypeVariables(
                exprWildcard.getExtendsBound(),
                castWildcard.getExtendsBound(),
                genericWildcard.getExtendsBound(),
                typeParameters,
                result);
            continue;
          }
          AnnotatedTypeMirror genericLower = genericWildcard.getSuperBound();
          if (covariantIndexes.contains(i)
              || genericLower.getKind() != TypeKind.TYPEVAR
              || exprWildcard.getUnderlyingType().getSuperBound() == null
              || castWildcard.getUnderlyingType().getSuperBound() == null) {
            continue;
          }
          Element typeVarElement =
              ((AnnotatedTypeVariable) genericLower).getUnderlyingType().asElement();
          AnnotatedTypeVariable typeParameter = typeParameters.get(typeVarElement);
          if (typeParameter == null
              || !AnnotationUtils.areSame(
                  genericLower.getPrimaryAnnotations(), typeParameter.getPrimaryAnnotations())) {
            continue;
          }
          AnnotatedTypeMirror exprLower = exprWildcard.getSuperBound();
          AnnotatedTypeMirror castLower = castWildcard.getSuperBound();
          // A wildcard or captured type variable stands for an unknown type.
          if (castLower.getKind() == TypeKind.WILDCARD
              || TypesUtils.isCapturedTypeVariable(castLower.getUnderlyingType())) {
            continue;
          }
          if (hasNoProperSupertypeWithin(exprLower, typeParameter.getUpperBound())
              && typeHierarchy.isSubtype(exprLower, castLower)
              && typeHierarchy.isSubtype(castLower, exprLower)) {
            result.add(typeVarElement);
          }
        }
      }
      default -> {
        // Another type determines no type variable.
      }
    }
  }

  /**
   * Returns true if {@code type} has no proper supertype that has the same Java type: that is, if
   * the primary qualifiers of {@code type} are the top qualifiers, and so are those of its array
   * components unless array components are invariant, and if no type argument within {@code type}
   * varies. This method is conservative: it returns false for a type that has a wildcard type
   * argument, for a raw type, and for a use of a type variable that has no primary qualifier. A use
   * of a type variable whose primary qualifiers are the top qualifiers, such as {@code @Tainted S},
   * has no proper supertype if no instantiation of the type variable has a type argument that can
   * be widened (see {@link #hasInstantiationsWithNoWiderTypeArguments}), as for {@code S extends
   * String}. A covariant type argument must itself have no proper supertype within the declared
   * upper bound of its type parameter. As {@link TypeHierarchy#isSubtype} does, this method ignores
   * the type arguments of {@code java.lang.Class}. For example, {@code @Tainted String} has no
   * proper supertype in the Tainting Checker, but {@code @Untainted String} does.
   *
   * @param type a type
   * @return true if {@code type} has no proper supertype that has the same Java type
   */
  private boolean hasNoProperSupertype(AnnotatedTypeMirror type) {
    return hasNoProperSupertypeWithin(type, null);
  }

  /**
   * Returns true if {@code type} has no proper supertype that has the same Java type and whose
   * primary qualifiers are subtypes of those of {@code upperBound}. This is {@link
   * #hasNoProperSupertype}, except that the primary qualifiers of {@code type} must be those of
   * {@code upperBound} (or supertypes of them) rather than the top qualifiers. {@code upperBound}
   * does not affect the treatment of array components and of type arguments. For example, within
   * the upper bound {@code @Untainted Object}, {@code @Untainted String} has no proper supertype in
   * the Tainting Checker.
   *
   * @param type a type
   * @param upperBound the declared upper bound of a type parameter whose type argument is a
   *     supertype of {@code type}, or null to use the top qualifiers
   * @return true if {@code type} has no proper supertype that has the same Java type and is within
   *     {@code upperBound}
   */
  private boolean hasNoProperSupertypeWithin(
      AnnotatedTypeMirror type, @Nullable AnnotatedTypeMirror upperBound) {
    return hasNoProperSupertypeWithin(type, upperBound, new ProperSupertypeSearch());
  }

  /** The state of a search by {@link BaseTypeVisitor#hasNoProperSupertypeWithin}. */
  private static final class ProperSupertypeSearch {
    /** The state of the searches for proper subtypes that this search performs. */
    final ProperSubtypeSearch subtypeSearch = new ProperSubtypeSearch(true);

    /**
     * The elements of the type variables for which {@link
     * BaseTypeVisitor#hasInstantiationsWithNoWiderTypeArguments} has returned true. Without this
     * cache, the work can grow exponentially; see {@link
     * ProperSubtypeSearch#withFixedTypeArguments}. A false result need not be cached, because it
     * makes the result of the whole search false.
     */
    final Set<Element> withNoWiderTypeArguments = new HashSet<>();

    /** Creates a new ProperSupertypeSearch. */
    ProperSupertypeSearch() {}
  }

  /**
   * Implements {@link #hasNoProperSupertypeWithin(AnnotatedTypeMirror, AnnotatedTypeMirror)}.
   *
   * @param type a type
   * @param upperBound the declared upper bound of a type parameter whose type argument is a
   *     supertype of {@code type}, or null to use the top qualifiers
   * @param search the state of the search
   * @return true if {@code type} has no proper supertype that has the same Java type and is within
   *     {@code upperBound}
   */
  private boolean hasNoProperSupertypeWithin(
      AnnotatedTypeMirror type,
      @Nullable AnnotatedTypeMirror upperBound,
      ProperSupertypeSearch search) {
    switch (type.getKind()) {
      case ARRAY -> {
        // With invariant array components, every supertype has the same components.
        if (!typeHierarchy.hasInvariantArrayComponents()
            && !hasNoProperSupertypeWithin(
                ((AnnotatedArrayType) type).getComponentType(), null, search)) {
          return false;
        }
      }
      case DECLARED -> {
        if (!typeArgumentsHaveNoProperSupertype((AnnotatedDeclaredType) type, search)) {
          return false;
        }
      }
      case TYPEVAR -> {
        // The type variable can be instantiated by a type whose type arguments can be widened, as
        // for `S` instantiated by `Box<@Untainted String>`: if Box is covariant, then `@Tainted
        // Box<@Untainted String>` has the proper supertype `@Tainted Box<@Tainted String>`.
        // The loop below checks the primary qualifiers; it returns false if there are none.
        if (!hasInstantiationsWithNoWiderTypeArguments((AnnotatedTypeVariable) type, search)) {
          return false;
        }
      }
      default -> {
        if (!type.getKind().isPrimitive()) {
          return false;
        }
      }
    }
    TypeMirror underlyingType = type.getUnderlyingType();
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      AnnotationMirror anno = type.getPrimaryAnnotationInHierarchy(top);
      AnnotationMirror max = top;
      if (upperBound != null) {
        AnnotationMirror boundAnno = upperBound.getAnnotationInHierarchy(top);
        if (boundAnno != null) {
          max = boundAnno;
        }
      }
      // isSubtypeShallow returns true if underlyingType is not relevant to the checker.
      if (anno == null || !qualHierarchy.isSubtypeShallow(max, anno, underlyingType)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if no type argument within {@code type}, including a type argument of an enclosing
   * type, can be replaced to yield a proper supertype of {@code type}, as defined by {@link
   * #hasNoProperSupertype}. The primary qualifiers of {@code type} are not examined. The declared
   * upper bound of a type parameter can exclude the proper supertypes of a type argument, as for
   * the type argument {@code @Untainted String} of {@code @Covariant(0) interface Box<E
   * extends @Untainted Object>}. The upper bound can mention another type parameter, as for
   * {@code @Covariant(1) interface Dep<A, B extends A>}, so this method substitutes the type
   * arguments of {@code type} into it: in {@code Dep<@Untainted String, @Untainted String>}, the
   * second type argument has no proper supertype. If the type argument for {@code A} can be
   * replaced too, then this method returns false when it examines that type argument.
   *
   * @param type a declared type
   * @param search the state of the search by {@link #hasNoProperSupertypeWithin}
   * @return true if no type argument within {@code type} can be replaced to yield a proper
   *     supertype of {@code type}
   */
  private boolean typeArgumentsHaveNoProperSupertype(
      AnnotatedDeclaredType type, ProperSupertypeSearch search) {
    if (TypesUtils.isClass(type.getUnderlyingType())) {
      // TypeHierarchy#isSubtype ignores the type arguments of Class.
      return true;
    }
    // Examine every level before substituting any type argument into a declared upper bound, which
    // can mention a type parameter of an enclosing class.
    for (AnnotatedDeclaredType level = type; level != null; level = level.getEnclosingType()) {
      if (level.isUnderlyingTypeRaw()) {
        return false;
      }
      for (AnnotatedTypeMirror typeArg : level.getTypeArguments()) {
        if (typeArg.getKind() == TypeKind.WILDCARD) {
          return false;
        }
      }
    }
    for (AnnotatedDeclaredType level = type; level != null; level = level.getEnclosingType()) {
      List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(level);
      if (covariantIndexes.isEmpty()) {
        continue;
      }
      List<AnnotatedTypeMirror> typeArgs = level.getTypeArguments();
      List<AnnotatedTypeParameterBounds> bounds =
          atypeFactory.typeVariablesFromUse(
              level, (TypeElement) level.getUnderlyingType().asElement());
      for (int i = 0; i < typeArgs.size(); i++) {
        if (covariantIndexes.contains(i)
            && !hasNoProperSupertypeWithin(
                typeArgs.get(i), bounds.get(i).getUpperBound(), search)) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * Returns true if no type that can instantiate the type variable {@code typeVar} has a type
   * argument that can be replaced to yield a proper supertype. That holds if every instantiation
   * has the type arguments of an upper bound of {@code typeVar} (see {@link
   * #hasInstantiationsWithFixedTypeArguments}), and those type arguments have no proper supertype.
   * For example, it holds for an upper bound {@code String}. It does not hold for an upper bound
   * {@code Object}, nor for {@code CovCell<@Untainted String>}, where {@code final class
   * CovCell<T>} is declared {@link org.checkerframework.framework.qual.Covariant}.
   *
   * <p>A true result is reused for the rest of the search; see {@link
   * ProperSupertypeSearch#withNoWiderTypeArguments}. The result does not depend on the primary
   * qualifiers of {@code typeVar}.
   *
   * @param typeVar a type variable
   * @param search the state of the search by {@link #hasNoProperSupertypeWithin}
   * @return true if no type that can instantiate {@code typeVar} has a type argument that can be
   *     replaced to yield a proper supertype
   */
  private boolean hasInstantiationsWithNoWiderTypeArguments(
      AnnotatedTypeVariable typeVar, ProperSupertypeSearch search) {
    Element typeVarElement = typeVar.getUnderlyingType().asElement();
    if (search.withNoWiderTypeArguments.contains(typeVarElement)) {
      return true;
    }
    // The first test returns false for a type variable that is reached again within its own bound,
    // as for `X extends Node<X>`, so the second test terminates.
    if (!hasInstantiationsWithFixedTypeArguments(typeVar, search.subtypeSearch)) {
      return false;
    }
    AnnotatedDeclaredType finalBound = finalUpperBound(typeVar);
    if (finalBound != null && typeArgumentsHaveNoProperSupertype(finalBound, search)) {
      search.withNoWiderTypeArguments.add(typeVarElement);
      return true;
    }
    return false;
  }

  /**
   * Returns true if {@code castArg} contains {@code exprArg}, treating the type argument as
   * invariant. If {@code castArg} is a wildcard, {@code exprArg} must lie within its bounds.
   * Otherwise, {@code exprArg} must be the same type as {@code castArg}.
   *
   * @param exprArg a type argument of the type of the casted expression
   * @param castArg the corresponding type argument of the type of the cast
   * @return true if {@code castArg} contains {@code exprArg}, treating the type argument as
   *     invariant
   */
  private boolean isContainedInvariantly(AnnotatedTypeMirror exprArg, AnnotatedTypeMirror castArg) {
    if (castArg.getKind() == TypeKind.WILDCARD) {
      // If exprArg is a wildcard, these calls compare with its lower and upper bound respectively.
      AnnotatedWildcardType wildcard = (AnnotatedWildcardType) castArg;
      return typeHierarchy.isSubtype(wildcard.getSuperBound(), exprArg)
          && typeHierarchy.isSubtype(exprArg, wildcard.getExtendsBound());
    }
    if (exprArg.getKind() == TypeKind.WILDCARD
        || TypesUtils.isCapturedTypeVariable(exprArg.getUnderlyingType())) {
      // exprArg stands for an unknown type, which might differ from castArg.
      return false;
    }
    return typeHierarchy.isSubtype(exprArg, castArg)
        && typeHierarchy.isSubtype(castArg, exprArg)
        && haveSameWildcardLowerBounds(exprArg, castArg);
  }

  /**
   * Returns true if each wildcard within {@code type1}, including within a type argument of an
   * enclosing type, has the same lower bound as the corresponding wildcard within {@code type2}.
   * {@link TypeHierarchy#isSubtype} compares a covariant type argument by subtyping, which does not
   * compare the lower bound of a wildcard: if {@code Box} is declared {@link
   * org.checkerframework.framework.qual.Covariant}, then {@code Box<? super @Untainted String>} and
   * {@code Box<? super @Tainted String>} are subtypes of each other, but they are not the same
   * type. Parts of the two types that do not correspond, such as a declared type and a type
   * variable, or raw types, are not compared. As {@link TypeHierarchy#isSubtype} does, this method
   * ignores the type arguments of {@code java.lang.Class}.
   *
   * @param type1 an annotated type
   * @param type2 an annotated type with the same Java type as {@code type1}
   * @return true if each wildcard within {@code type1} has the same lower bound as the
   *     corresponding wildcard within {@code type2}
   */
  private boolean haveSameWildcardLowerBounds(
      AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
    return haveSameWildcardLowerBounds(
        type1, type2, Collections.newSetFromMap(new IdentityHashMap<>()));
  }

  /**
   * Implements {@link #haveSameWildcardLowerBounds(AnnotatedTypeMirror, AnnotatedTypeMirror)}. A
   * type can be cyclic, as for a wildcard whose bound contains the wildcard itself, so this method
   * does not compare a part of {@code type1} that it has already compared or is comparing.
   *
   * @param type1 an annotated type
   * @param type2 an annotated type with the same Java type as {@code type1}
   * @param visited the parts of the first type that have been compared or are being compared,
   *     compared by reference equality
   * @return true if each wildcard within {@code type1} has the same lower bound as the
   *     corresponding wildcard within {@code type2}
   */
  private boolean haveSameWildcardLowerBounds(
      AnnotatedTypeMirror type1, AnnotatedTypeMirror type2, Set<AnnotatedTypeMirror> visited) {
    if (type1.getKind() != type2.getKind() || !visited.add(type1)) {
      return true;
    }
    switch (type1.getKind()) {
      case ARRAY -> {
        return haveSameWildcardLowerBounds(
            ((AnnotatedArrayType) type1).getComponentType(),
            ((AnnotatedArrayType) type2).getComponentType(),
            visited);
      }
      case WILDCARD -> {
        AnnotatedWildcardType wildcard1 = (AnnotatedWildcardType) type1;
        AnnotatedWildcardType wildcard2 = (AnnotatedWildcardType) type2;
        AnnotatedTypeMirror superBound1 = wildcard1.getSuperBound();
        AnnotatedTypeMirror superBound2 = wildcard2.getSuperBound();
        return typeHierarchy.isSubtype(superBound1, superBound2)
            && typeHierarchy.isSubtype(superBound2, superBound1)
            && haveSameWildcardLowerBounds(superBound1, superBound2, visited)
            && haveSameWildcardLowerBounds(
                wildcard1.getExtendsBound(), wildcard2.getExtendsBound(), visited);
      }
      case DECLARED -> {
        AnnotatedDeclaredType level1 = (AnnotatedDeclaredType) type1;
        AnnotatedDeclaredType level2 = (AnnotatedDeclaredType) type2;
        if (TypesUtils.isClass(level1.getUnderlyingType())) {
          // TypeHierarchy#isSubtype ignores the type arguments of Class, so a difference in them
          // does not make the types differ.  Class is a top-level class, so it has no enclosing
          // type.
          return true;
        }
        for (;
            level1 != null && level2 != null;
            level1 = level1.getEnclosingType(), level2 = level2.getEnclosingType()) {
          if (level1.isUnderlyingTypeRaw() || level2.isUnderlyingTypeRaw()) {
            continue;
          }
          List<AnnotatedTypeMirror> typeArgs1 = level1.getTypeArguments();
          List<AnnotatedTypeMirror> typeArgs2 = level2.getTypeArguments();
          if (typeArgs1.size() != typeArgs2.size()) {
            continue;
          }
          for (int i = 0; i < typeArgs1.size(); i++) {
            if (!haveSameWildcardLowerBounds(typeArgs1.get(i), typeArgs2.get(i), visited)) {
              return false;
            }
          }
        }
        return true;
      }
      default -> {
        return true;
      }
    }
  }

  /**
   * Returns the supertypes of {@code genericCastType} whose type arguments a non-raw Java type
   * {@code exprTM} determines. If {@code genericCastType} has a supertype with the same erasure as
   * {@code exprTM}, the result is that supertype; for example, for {@code List<E>} and {@code
   * Collection<String>}, it is {@code Collection<E>}. Otherwise, if the Java types are unrelated,
   * the result is each generic supertype G of {@code genericCastType} such that the erasure of
   * {@code exprTM} is a subtype of the erasure of G and {@link
   * #isSidecastSafeIncludingTypeArguments} compares the views of {@code exprTM} and {@code castTM}
   * as instances of G; for example, for {@code B<T>} and {@code A<String>} that both extend {@code
   * Iterable<T>}, it is {@code Iterable<T>}.
   *
   * @param genericCastType a generic class, with its type parameters as type arguments
   * @param castTM the Java type of the cast, an instantiation of {@code genericCastType}
   * @param exprTM a Java type that is not raw
   * @return the supertypes of {@code genericCastType} whose type arguments {@code exprTM}
   *     determines
   */
  private List<Type> determinedSupertypes(
      DeclaredType genericCastType, TypeMirror castTM, TypeMirror exprTM) {
    Type asExprType =
        (Type)
            TypesUtils.asSuper(
                genericCastType, types.erasure(exprTM), atypeFactory.getProcessingEnv());
    if (asExprType != null) {
      return Collections.singletonList(asExprType);
    }
    List<Type> result = new ArrayList<>();
    Set<Element> visited = new HashSet<>();
    ArrayDeque<TypeMirror> worklist = new ArrayDeque<>(types.directSupertypes(genericCastType));
    while (!worklist.isEmpty()) {
      TypeMirror supertype = worklist.remove();
      if (!(supertype instanceof DeclaredType declaredSupertype)
          || !visited.add(declaredSupertype.asElement())) {
        continue;
      }
      worklist.addAll(types.directSupertypes(supertype));
      if (!declaredSupertype.getTypeArguments().isEmpty()
          && TypesUtils.isErasedSubtype(exprTM, supertype, types)
          && isComparedSidecastProjection(exprTM, castTM, supertype)) {
        result.add((Type) supertype);
      }
    }
    return result;
  }

  /**
   * Returns true if {@link #isSidecastSafeIncludingTypeArguments} compares the views of {@code
   * exprTM} and {@code castTM} as instances of the class of {@code supertype}: that is, if the view
   * of {@code exprTM} is not raw and is a Java subtype of the view of {@code castTM}. Otherwise,
   * that method skips the comparison, rejects the cast, or compares upper bounds of the type
   * arguments of the view of {@code exprTM} (see {@link #withTypeArgumentUpperBounds}); this method
   * conservatively treats each of these as not determining the qualifiers of the type arguments of
   * {@code castTM}.
   *
   * @param exprTM a Java type whose erasure is a subtype of the erasure of {@code supertype}
   * @param castTM the Java type of the cast
   * @param supertype a generic supertype of the class of {@code castTM}
   * @return true if {@link #isSidecastSafeIncludingTypeArguments} compares the views of {@code
   *     exprTM} and {@code castTM} as instances of the class of {@code supertype}
   */
  private boolean isComparedSidecastProjection(
      TypeMirror exprTM, TypeMirror castTM, TypeMirror supertype) {
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    Type exprProjection = (Type) TypesUtils.asSuper(exprTM, supertype, env);
    Type castProjection = (Type) TypesUtils.asSuper(castTM, supertype, env);
    return exprProjection != null
        && !exprProjection.isRaw()
        && castProjection != null
        && types.isSubtype(exprProjection, castProjection);
  }

  /**
   * Returns true if {@code castArg} contains every subtype of {@code exprArg} that the type
   * argument of a value of the class of the cast can be. A covariant type argument of the value can
   * be any subtype of the type argument {@code exprArg} of the expression type that the declaration
   * of the class of the cast permits.
   *
   * <p>If {@code castArg} is a wildcard, its upper bound must be a supertype of {@code exprArg}. If
   * the wildcard has an explicit lower bound, as in {@code ? super String}, then every possible
   * type argument of the value must be a supertype of that bound. That holds if an invariant
   * position determines the type parameter (see {@link #collectDeterminedTypeVariables}), because
   * {@link TypeHierarchy#isSubtype} compared that position with the wildcard. A lower bound of
   * {@code exprArg} does not suffice, because {@code exprArg} is only an upper bound on the type
   * argument of the value. If the type parameter is a covariant type parameter of the class of the
   * cast, as for {@code @Covariant(0) interface ReadView<T> extends View<T>}, then a value whose
   * type argument is a subtype of {@code exprArg} can be widened to have as its type argument the
   * upper bound of the wildcard, which the wildcard contains. Otherwise, the bound must be a
   * subtype of {@code exprArg} and have no proper subtype that the declared lower bound of the type
   * parameter permits (see {@link #hasNoProperSubtype(AnnotatedTypeMirror, AnnotationMirrorSet)}).
   * A wildcard without an explicit lower bound, such as {@code ? extends String}, contains every
   * subtype of its upper bound, unless the primary annotation of the wildcard, which is its lower
   * bound, is not the bottom qualifier: in the Nullness Checker, {@code @Nullable ?
   * extends @Nullable String} does not contain {@code @NonNull String}. Such a lower bound is
   * checked like an explicit one. If {@code castArg} is not a wildcard, {@link
   * #partContainsEverySubtype} compares the parts of {@code exprArg} with those of {@code castArg}.
   *
   * @param exprArg a covariant type argument of the type of the casted expression
   * @param castArg the corresponding type argument of the type of the cast
   * @param genericArg the corresponding type argument of the result of {@link
   *     #genericCastTypeAsSuper}, or null if it is unknown
   * @param covariantCastTypeParameters the type parameters of the class of the cast that are
   *     declared {@link org.checkerframework.framework.qual.Covariant}
   * @param determinedCastTypeParameters the type parameters of the class of the cast that an
   *     invariant position determines; see {@link #collectDeterminedTypeVariables}
   * @param fixedHierarchies the top qualifiers of the hierarchies in which the declaration of the
   *     class of the cast fixes the primary qualifier of {@code castArg}; see {@link
   *     #declarationFixedHierarchies}
   * @return true if {@code castArg} contains every subtype of {@code exprArg} that the type
   *     argument of a value of the class of the cast can be
   */
  private boolean containsEverySubtype(
      AnnotatedTypeMirror exprArg,
      AnnotatedTypeMirror castArg,
      @Nullable TypeMirror genericArg,
      List<TypeParameterElement> covariantCastTypeParameters,
      Set<Element> determinedCastTypeParameters,
      AnnotationMirrorSet fixedHierarchies) {
    if (castArg.getKind() == TypeKind.WILDCARD) {
      AnnotatedWildcardType wildcard = (AnnotatedWildcardType) castArg;
      if (!typeHierarchy.isSubtype(exprArg, wildcard.getExtendsBound())) {
        return false;
      }
      if (wildcard.getUnderlyingType().getSuperBound() == null
          && hasOnlyBottomQualifiers(wildcard.getSuperBound())) {
        // The lower bound excludes no type argument.
        return true;
      }
      // A lower bound of exprArg does not constrain the type argument of the value, because exprArg
      // is covariant: a value of type `ViewB<@Untainted String>` can be widened to `View<@Tainted
      // String>` and then to `View<? super @Tainted String>`.  An invariant position that
      // determines the type parameter does constrain it.
      AnnotationMirrorSet typeParameterLowerBound = null;
      if (genericArg != null && genericArg.getKind() == TypeKind.TYPEVAR) {
        Element typeParameter = ((TypeVariable) genericArg).asElement();
        if (determinedCastTypeParameters.contains(typeParameter)) {
          return true;
        }
        if (covariantCastTypeParameters.contains(typeParameter)) {
          // The class of the cast is covariant in the type parameter, so a value whose type
          // argument is a subtype of exprArg can be widened to have as its type argument the upper
          // bound of the wildcard, which the wildcard contains.
          return true;
        }
        // The declared lower bound of the type parameter can exclude the type arguments that are
        // not supertypes of the wildcard's lower bound, as for `interface Exact<@Tainted T extends
        // @Tainted Object> extends View<T>`.
        typeParameterLowerBound = declaredLowerBoundAnnotations(typeParameter);
      }
      AnnotatedTypeMirror superBound = wildcard.getSuperBound();
      // Treat a qualifier parameter as invariant only if superBound and exprArg have the same Java
      // type.  Otherwise, the Java type of exprArg can be a supertype of that of superBound that
      // has no qualifier parameter, so a subtype of exprArg can have any qualifier.
      boolean sameJavaType =
          types.isSameType(superBound.getUnderlyingType(), exprArg.getUnderlyingType());
      return hasNoProperSubtype(
              superBound, typeParameterLowerBound, new ProperSubtypeSearch(sameJavaType))
          && typeHierarchy.isSubtype(superBound, exprArg);
    }
    return partContainsEverySubtype(
        exprArg,
        castArg,
        genericArg,
        covariantCastTypeParameters,
        determinedCastTypeParameters,
        fixedHierarchies);
  }

  /**
   * Returns true if each primary qualifier of {@code type} is the bottom qualifier of its
   * hierarchy, as for the implicit lower bound of {@code ? extends String}. A hierarchy in which
   * {@code type} has no primary qualifier is not examined.
   *
   * @param type an annotated type, such as the lower bound of a wildcard
   * @return true if each primary qualifier of {@code type} is the bottom qualifier of its hierarchy
   */
  private boolean hasOnlyBottomQualifiers(AnnotatedTypeMirror type) {
    TypeMirror underlyingType = type.getUnderlyingType();
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      AnnotationMirror anno = type.getPrimaryAnnotationInHierarchy(top);
      // isSubtypeShallow returns true if underlyingType is not relevant to the checker.
      if (anno != null
          && !qualHierarchy.isSubtypeShallow(
              anno, qualHierarchy.getBottomAnnotation(top), underlyingType)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if {@code castPart} contains every subtype of {@code exprPart} that the
   * corresponding part of the type argument of a value of the class of the cast can be. Here {@code
   * castPart} is {@code genericPart} with the type arguments of the cast substituted for the type
   * parameters of its class.
   *
   * <p>A part of {@code genericPart} that mentions no type variable is fixed by the declaration of
   * the class of the cast, as for {@code interface FixedView extends View<@Nullable String>}: every
   * value of the class has that part. The primary qualifiers of a declared type or array within
   * {@code genericPart} are written in the declaration, so they are fixed too. A type variable
   * within an invariant type argument of {@code genericPart} that is not a wildcard, as {@code T}
   * in {@code interface NestedView<T> extends View<@Nullable List<T>>}, is determined by that type
   * argument, which {@link TypeHierarchy#isSubtype} compared invariantly.
   *
   * <p>Only a type variable at a covariant position, which is not within an invariant type argument
   * except as the upper bound of a wildcard, can be instantiated by a proper subtype of the
   * corresponding part of {@code exprPart}. If the type variable is a covariant type parameter of
   * the class of the cast, as for {@code @Covariant(0) interface ReadView<T> extends View<T>}, then
   * that part of {@code exprPart} must be a subtype of the corresponding part of {@code castPart}:
   * a value of type {@code View<@NonNull String>} that is a {@code ReadView} is a {@code
   * ReadView<@Nullable String>}. If another position determines the type variable (see {@link
   * #collectDeterminedTypeVariables}), as for {@code interface Both<T> extends View2<T, T>} where
   * only the first type parameter of {@code View2} is covariant, then {@link
   * TypeHierarchy#isSubtype} compared it invariantly at that position. Otherwise, the corresponding
   * part of {@code castPart} must be a wildcard that contains every subtype of the part of {@code
   * exprPart} (see {@link #containsEverySubtype}), or else it must contain the part of {@code
   * exprPart}, which must have no proper subtype that the declared bounds of the type variable
   * permit (see {@link #hasNoProperSubtype(AnnotatedTypeMirror, AnnotationMirrorSet)}). A primary
   * qualifier that the declaration writes on the occurrence of the type variable, as in the first
   * type argument of {@code interface W<E> extends V<@Nullable E, E>}, fixes the primary qualifier
   * of the part in its hierarchy, so the qualifiers of the part in that hierarchy are not compared,
   * and the part need not lack a proper subtype in that hierarchy. Because javac drops such a
   * qualifier when it substitutes into an indirect supertype, {@code fixedHierarchies} gives the
   * hierarchies that the annotated supertype fixes at the type argument itself.
   *
   * <p>If {@code exprPart} is a wildcard without an explicit lower bound, it stands for its upper
   * bound.
   *
   * @param exprPart a covariant type argument of the type of the casted expression, or a part of
   *     one
   * @param castPart the corresponding type argument, or part of one, of the type of the cast
   * @param genericPart the corresponding type argument, or part of one, of the result of {@link
   *     #genericCastTypeAsSuper}, or null if it is unknown
   * @param covariantCastTypeParameters the type parameters of the class of the cast that are
   *     declared {@link org.checkerframework.framework.qual.Covariant}
   * @param determinedCastTypeParameters the type parameters of the class of the cast that an
   *     invariant position determines; see {@link #collectDeterminedTypeVariables}
   * @param fixedHierarchies the top qualifiers of the hierarchies in which the declaration of the
   *     class of the cast fixes the primary qualifier of {@code castPart}; see {@link
   *     #declarationFixedHierarchies}. Empty for a proper part of a type argument.
   * @return true if {@code castPart} contains every subtype of {@code exprPart} that the
   *     corresponding part of the type argument of a value of the class of the cast can be
   */
  private boolean partContainsEverySubtype(
      AnnotatedTypeMirror exprPart,
      AnnotatedTypeMirror castPart,
      @Nullable TypeMirror genericPart,
      List<TypeParameterElement> covariantCastTypeParameters,
      Set<Element> determinedCastTypeParameters,
      AnnotationMirrorSet fixedHierarchies) {
    if (exprPart.getKind() == TypeKind.WILDCARD
        && ((AnnotatedWildcardType) exprPart).getUnderlyingType().getSuperBound() == null) {
      // exprPart is at a covariant position, where `? extends U` permits the same types as `U`.
      // For example, the upper bound of `X extends View<? extends List<String>>` is not captured.
      exprPart = ((AnnotatedWildcardType) exprPart).getExtendsBound();
    }
    if (genericPart == null) {
      return isContainedWithNoProperSubtype(exprPart, castPart);
    }
    if (!containsTypeVariable(genericPart)) {
      return true;
    }
    switch (genericPart.getKind()) {
      case TYPEVAR -> {
        if (castPart.getKind() == TypeKind.WILDCARD) {
          return containsEverySubtype(
              exprPart,
              castPart,
              genericPart,
              covariantCastTypeParameters,
              determinedCastTypeParameters,
              fixedHierarchies);
        }
        // An occurrence such as `@Nullable T` fixes the primary qualifier of this part in its
        // hierarchy, whatever the type argument for T, so the part does not vary there, and the
        // qualifier of exprPart there does not matter.
        AnnotationMirrorSet fixed = new AnnotationMirrorSet(annotatedHierarchies(genericPart));
        fixed.addAll(fixedHierarchies);
        AnnotatedTypeMirror castPartWithFixed = withPrimaryAnnotationsOf(castPart, exprPart, fixed);
        Element typeParameter = ((TypeVariable) genericPart).asElement();
        if (covariantCastTypeParameters.contains(typeParameter)) {
          return typeHierarchy.isSubtype(exprPart, castPartWithFixed);
        }
        if (determinedCastTypeParameters.contains(typeParameter)) {
          return true;
        }
        // The declared lower bound of the type parameter can exclude the proper subtypes of
        // exprPart, as for `interface Exact<@Tainted T extends @Tainted Object> extends View<T>`.
        return isContainedInvariantly(exprPart, castPartWithFixed)
            && hasNoProperSubtype(
                exprPart,
                withTopsInHierarchies(declaredLowerBoundAnnotations(typeParameter), fixed));
      }
      case ARRAY -> {
        if (exprPart.getKind() == TypeKind.ARRAY && castPart.getKind() == TypeKind.ARRAY) {
          return partContainsEverySubtype(
              ((AnnotatedArrayType) exprPart).getComponentType(),
              ((AnnotatedArrayType) castPart).getComponentType(),
              ((ArrayType) genericPart).getComponentType(),
              covariantCastTypeParameters,
              determinedCastTypeParameters,
              AnnotationMirrorSet.emptySet());
        }
      }
      case DECLARED -> {
        if (exprPart.getKind() == TypeKind.DECLARED && castPart.getKind() == TypeKind.DECLARED) {
          return declaredPartContainsEverySubtype(
              (AnnotatedDeclaredType) exprPart,
              (AnnotatedDeclaredType) castPart,
              (DeclaredType) genericPart,
              covariantCastTypeParameters,
              determinedCastTypeParameters);
        }
      }
      default -> {
        // A wildcard or another type that might vary.
      }
    }
    return isContainedWithNoProperSubtype(exprPart, castPart);
  }

  /**
   * Returns true if {@link #partContainsEverySubtype} holds for each covariant type argument of
   * {@code exprPart} and of its enclosing types, and for the upper bound of each wildcard type
   * argument whose bounds mention a type variable. An invariant type argument that is not a
   * wildcard determines the type variables within it, and the declaration fixes the primary
   * qualifiers of {@code exprPart}. Each type variable that the lower bound of a wildcard type
   * argument mentions must be determined by an invariant position (see {@link
   * #collectDeterminedTypeVariables}) or by the lower bound itself (see {@link
   * #collectLowerBoundDeterminedTypeVariables}). The type arguments of {@code java.lang.Class},
   * which {@link TypeHierarchy#isSubtype} ignores, are not examined.
   *
   * @param exprPart a part of a covariant type argument of the type of the casted expression
   * @param castPart the corresponding part of the type argument of the type of the cast
   * @param genericPart the corresponding part of the result of {@link #genericCastTypeAsSuper},
   *     which mentions a type variable
   * @param covariantCastTypeParameters the type parameters of the class of the cast that are
   *     declared {@link org.checkerframework.framework.qual.Covariant}
   * @param determinedCastTypeParameters the type parameters of the class of the cast that an
   *     invariant position determines; see {@link #collectDeterminedTypeVariables}
   * @return true if {@link #partContainsEverySubtype} holds for each covariant type argument of
   *     {@code exprPart} and of its enclosing types, and for the upper bound of each wildcard type
   *     argument whose bounds mention a type variable
   */
  private boolean declaredPartContainsEverySubtype(
      AnnotatedDeclaredType exprPart,
      AnnotatedDeclaredType castPart,
      DeclaredType genericPart,
      List<TypeParameterElement> covariantCastTypeParameters,
      Set<Element> determinedCastTypeParameters) {
    if (TypesUtils.isClass(exprPart.getUnderlyingType())) {
      // The qualifiers of the type arguments of Class never matter, as for `interface Child<T>
      // extends View<Pair<Class<? super T>, T>>`, and Class has no enclosing type.  The declaration
      // fixes the primary qualifier of exprPart.
      return true;
    }
    AnnotatedDeclaredType exprLevel = exprPart;
    AnnotatedDeclaredType castLevel = castPart;
    TypeMirror genericLevel = genericPart;
    while (exprLevel != null && castLevel != null && genericLevel.getKind() == TypeKind.DECLARED) {
      List<AnnotatedTypeMirror> exprArgs = exprLevel.getTypeArguments();
      List<AnnotatedTypeMirror> castArgs = castLevel.getTypeArguments();
      List<? extends TypeMirror> genericArgs = ((DeclaredType) genericLevel).getTypeArguments();
      if (exprLevel.isUnderlyingTypeRaw()
          || castLevel.isUnderlyingTypeRaw()
          || exprArgs.size() != genericArgs.size()
          || castArgs.size() != genericArgs.size()) {
        return isContainedWithNoProperSubtype(exprPart, castPart);
      }
      // An invariant type argument that is a wildcard does not determine the type variables within
      // its bounds.  For example, for `interface V<T> extends View<List<? extends T>>`, a value of
      // type View<List<? extends @Nullable String>> can be a V<@NonNull String>.  The upper bound
      // of the wildcard is a covariant position, and a lower bound that mentions a type variable is
      // not determined.
      for (int i = 0; i < genericArgs.size(); i++) {
        TypeMirror genericArg = genericArgs.get(i);
        if (genericArg.getKind() != TypeKind.WILDCARD || !containsTypeVariable(genericArg)) {
          continue;
        }
        WildcardType genericWildcard = (WildcardType) genericArg;
        AnnotatedTypeMirror exprArg = exprArgs.get(i);
        AnnotatedTypeMirror castArg = castArgs.get(i);
        // A lower bound whose type variables an invariant position determines is fixed, as for
        // `interface Both<T> extends View2<List<? super T>, T>`.  So is a lower bound that
        // determines its type variable; see collectLowerBoundDeterminedTypeVariables.
        if (exprArg.getKind() != TypeKind.WILDCARD
            || castArg.getKind() != TypeKind.WILDCARD
            || !areTypeVariablesDetermined(
                genericWildcard.getSuperBound(), determinedCastTypeParameters)) {
          return false;
        }
        TypeMirror genericExtendsBound = genericWildcard.getExtendsBound();
        if (genericExtendsBound != null
            && !partContainsEverySubtype(
                ((AnnotatedWildcardType) exprArg).getExtendsBound(),
                ((AnnotatedWildcardType) castArg).getExtendsBound(),
                genericExtendsBound,
                covariantCastTypeParameters,
                determinedCastTypeParameters,
                AnnotationMirrorSet.emptySet())) {
          return false;
        }
      }
      // The loop above handled each wildcard type argument of genericLevel, and the declaration
      // fixes a wildcard that mentions no type variable.
      for (int i : typeHierarchy.getCovariantArgIndexes(exprLevel)) {
        if (0 <= i
            && i < genericArgs.size()
            && genericArgs.get(i).getKind() != TypeKind.WILDCARD
            && !partContainsEverySubtype(
                exprArgs.get(i),
                castArgs.get(i),
                genericArgs.get(i),
                covariantCastTypeParameters,
                determinedCastTypeParameters,
                AnnotationMirrorSet.emptySet())) {
          return false;
        }
      }
      exprLevel = exprLevel.getEnclosingType();
      castLevel = castLevel.getEnclosingType();
      genericLevel = ((DeclaredType) genericLevel).getEnclosingType();
    }
    if (exprLevel != null || castLevel != null || genericLevel.getKind() == TypeKind.DECLARED) {
      // The enclosing types of exprPart, castPart, and genericPart do not correspond.
      return isContainedWithNoProperSubtype(exprPart, castPart);
    }
    return true;
  }

  /**
   * Returns true if {@code castPart} contains {@code exprPart}, treating it as invariant, and
   * {@code exprPart} has no proper subtype, so that {@code castPart} contains every subtype of
   * {@code exprPart}.
   *
   * @param exprPart a type argument, or a part of one, of the type of the casted expression
   * @param castPart the corresponding type argument, or part of one, of the type of the cast
   * @return true if {@code castPart} contains {@code exprPart} and {@code exprPart} has no proper
   *     subtype
   */
  private boolean isContainedWithNoProperSubtype(
      AnnotatedTypeMirror exprPart, AnnotatedTypeMirror castPart) {
    return isContainedInvariantly(exprPart, castPart) && hasNoProperSubtype(exprPart);
  }

  /**
   * Returns true if {@code type} has no proper subtype that has the same Java type: that is, if the
   * primary qualifiers of {@code type} are the bottom qualifiers, and so are those of its array
   * components unless array components are invariant (see {@link
   * TypeHierarchy#hasInvariantArrayComponents}), and if no type argument within {@code type},
   * including a type argument of an enclosing type, varies. A type argument varies if it is a
   * wildcard that has an explicit lower bound or whose upper bound has a proper subtype, or if it
   * is covariant and has a proper subtype. For example, {@code @NonNull String} has no proper
   * subtype in the Nullness Checker, but {@code @NonNull List<? extends @Nullable String>} has the
   * proper subtype {@code @NonNull List<? extends @NonNull String>}. A raw type, whose type
   * arguments are unknown, can have a proper subtype. The qualifiers of a type variable that has no
   * primary qualifier are subtypes of those of its upper bound. A type variable can have a proper
   * subtype unless the type arguments of every type that can instantiate it are fixed; see {@link
   * #hasInstantiationsWithFixedTypeArguments}.
   *
   * <p>The primary qualifiers of a type whose Java type is not relevant to the checker (see {@link
   * GenericAnnotatedTypeFactory#isRelevant(TypeMirror)}) are not tracked, so they do not vary.
   * Neither does the primary qualifier of a declared type in a hierarchy in which its class has a
   * qualifier parameter (see {@link org.checkerframework.framework.qual.HasQualifierParameter}),
   * because {@link TypeHierarchy#isSubtype} compares such qualifiers invariantly.
   *
   * <p>A type can be cyclic, as for the type variable {@code X} in {@code X extends Node<X>}, where
   * {@code final class Node<T>} is declared {@link org.checkerframework.framework.qual.Covariant},
   * or for a wildcard whose bound contains the wildcard itself. A type variable or wildcard that is
   * reached again while it is being examined is conservatively treated as having a proper subtype.
   *
   * @param type a type argument, or a part of one
   * @return true if {@code type} has no proper subtype that has the same Java type
   */
  private boolean hasNoProperSubtype(AnnotatedTypeMirror type) {
    return hasNoProperSubtype(type, null);
  }

  /**
   * Returns true if {@code type} has no proper subtype that has the same Java type and whose
   * primary qualifiers are supertypes of {@code primaryLowerBound}. This is like {@link
   * #hasNoProperSubtype(AnnotatedTypeMirror)}, but the primary qualifiers of {@code type} need only
   * be subtypes of {@code primaryLowerBound}, rather than the bottom qualifiers.
   *
   * @param type a type argument, or a part of one
   * @param primaryLowerBound a lower bound on the primary qualifiers of the possible subtypes of
   *     {@code type}, or null to use the bottom qualifiers. A hierarchy that has no qualifier in
   *     the set uses its bottom qualifier.
   * @return true if {@code type} has no proper subtype that has the same Java type and whose
   *     primary qualifiers are supertypes of {@code primaryLowerBound}
   */
  private boolean hasNoProperSubtype(
      AnnotatedTypeMirror type, @Nullable AnnotationMirrorSet primaryLowerBound) {
    return hasNoProperSubtype(type, primaryLowerBound, new ProperSubtypeSearch(true));
  }

  /** The state of a search by {@link BaseTypeVisitor#hasNoProperSubtype(AnnotatedTypeMirror)}. */
  private static final class ProperSubtypeSearch {
    /**
     * The elements of the type variables and the wildcards that are being examined; see {@link
     * BaseTypeVisitor#hasNoProperSubtype(AnnotatedTypeMirror)}. Compared by reference equality.
     */
    final Set<Object> inProgress = Collections.newSetFromMap(new IdentityHashMap<>());

    /**
     * The elements of the type variables for which {@link
     * BaseTypeVisitor#hasInstantiationsWithFixedTypeArguments} has returned true. That result does
     * not depend on {@link #inProgress}: a type variable that is reached again only makes a result
     * false, so a true result is a proof that holds in any search. Without this cache, the work can
     * grow exponentially, as for type variables {@code X1 extends Pair<X0, X0>}, {@code X2 extends
     * Pair<X1, X1>}, and so on, where {@code final class Pair} is covariant in both type
     * parameters.
     */
    final Set<Element> withFixedTypeArguments = new HashSet<>();

    /**
     * True if the primary qualifier of a declared type does not vary in a hierarchy in which its
     * class has a qualifier parameter.
     */
    final boolean invariantQualifierParameters;

    /**
     * Creates a new ProperSubtypeSearch.
     *
     * @param invariantQualifierParameters true if the primary qualifier of a declared type does not
     *     vary in a hierarchy in which its class has a qualifier parameter
     */
    ProperSubtypeSearch(boolean invariantQualifierParameters) {
      this.invariantQualifierParameters = invariantQualifierParameters;
    }
  }

  /**
   * Implements {@link #hasNoProperSubtype(AnnotatedTypeMirror, AnnotationMirrorSet)}.
   *
   * @param type a type argument, or a part of one
   * @param primaryLowerBound a lower bound on the primary qualifiers of the possible subtypes of
   *     {@code type}, or null to use the bottom qualifiers
   * @param search the state of the search
   * @return true if {@code type} has no proper subtype that has the same Java type and whose
   *     primary qualifiers are supertypes of {@code primaryLowerBound}
   */
  private boolean hasNoProperSubtype(
      AnnotatedTypeMirror type,
      @Nullable AnnotationMirrorSet primaryLowerBound,
      ProperSubtypeSearch search) {
    switch (type.getKind()) {
      case ARRAY -> {
        // With invariant array components, every subtype has the same components.
        if (!typeHierarchy.hasInvariantArrayComponents()
            && !hasNoProperSubtype(((AnnotatedArrayType) type).getComponentType(), null, search)) {
          return false;
        }
      }
      case DECLARED -> {
        if (!typeArgumentsHaveNoProperSubtype((AnnotatedDeclaredType) type, search)) {
          return false;
        }
      }
      case TYPEVAR -> {
        // The type variable can be instantiated by a type whose type arguments vary, as for
        // `X extends @Untainted Object` instantiated by `@Untainted Box<@Tainted String>`, which
        // has the proper subtype `@Untainted Box<@Untainted String>` if Box is covariant.
        if (!hasInstantiationsWithFixedTypeArguments((AnnotatedTypeVariable) type, search)) {
          return false;
        }
      }
      case NULL -> {
        // handled below
      }
      default -> {
        if (!type.getKind().isPrimitive()) {
          return false;
        }
      }
    }
    TypeMirror underlyingType = type.getUnderlyingType();
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      AnnotationMirror anno = type.getPrimaryAnnotationInHierarchy(top);
      if (anno == null && type.getKind() == TypeKind.TYPEVAR) {
        // A type variable with no primary qualifier has a qualifier that is a subtype of that of
        // its upper bound, as for `X extends @Untainted Object`.
        anno = AnnotatedTypes.findEffectiveAnnotationInHierarchy(qualHierarchy, type, top);
      }
      if (anno == null) {
        return false;
      }
      if (search.invariantQualifierParameters
          && type.getKind() == TypeKind.DECLARED
          && atypeFactory.hasQualifierParameterInHierarchy(type, top)) {
        // TypeHierarchy#isSubtype requires the qualifiers to be equivalent.
        continue;
      }
      AnnotationMirror lowerBound =
          primaryLowerBound == null
              ? null
              : qualHierarchy.findAnnotationInHierarchy(primaryLowerBound, top);
      if (lowerBound == null) {
        lowerBound = qualHierarchy.getBottomAnnotation(top);
      }
      // isSubtypeShallow returns true if underlyingType is not relevant to the checker.
      if (!qualHierarchy.isSubtypeShallow(anno, lowerBound, underlyingType)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if no type argument within {@code type}, including a type argument of an enclosing
   * type, varies, as defined by {@link #hasNoProperSubtype(AnnotatedTypeMirror)}. The primary
   * qualifiers of {@code type} are not examined. As {@link TypeHierarchy#isSubtype} does, this
   * method ignores the type arguments of {@code java.lang.Class}: for example, {@code Class<?
   * extends @Nullable String>} and {@code Class<? extends @NonNull String>} are subtypes of each
   * other, so a variation in them is not a proper subtype.
   *
   * @param type a declared type
   * @param search the state of the search by {@link #hasNoProperSubtype(AnnotatedTypeMirror)}
   * @return true if no type argument within {@code type} varies
   */
  private boolean typeArgumentsHaveNoProperSubtype(
      AnnotatedDeclaredType type, ProperSubtypeSearch search) {
    if (TypesUtils.isClass(type.getUnderlyingType())) {
      // TypeHierarchy#isSubtype ignores the type arguments of Class, even if Class is raw.  Class
      // is a top-level class, so it has no enclosing type.
      return true;
    }
    // Examine the type arguments of the type and of each of its enclosing types, such as the
    // type argument of Outer<T> in Outer<T>.Inner.
    for (AnnotatedDeclaredType level = type; level != null; level = level.getEnclosingType()) {
      // The type arguments of a raw type are unknown.  Also, the synthetic wildcard type
      // argument of a raw type can be recursive, as for `class Node<T extends Node> {}`.
      if (level.isUnderlyingTypeRaw()) {
        return false;
      }
      List<AnnotatedTypeMirror> typeArgs = level.getTypeArguments();
      for (AnnotatedTypeMirror typeArg : typeArgs) {
        if (typeArg.getKind() == TypeKind.WILDCARD
            && !isWildcardWithNoProperSubtype((AnnotatedWildcardType) typeArg, search)) {
          return false;
        }
      }
      // The loop above handled each wildcard type argument.
      List<? extends TypeParameterElement> typeParameters =
          ((TypeElement) level.getUnderlyingType().asElement()).getTypeParameters();
      for (int i : typeHierarchy.getCovariantArgIndexes(level)) {
        if (0 <= i
            && i < typeArgs.size()
            && typeArgs.get(i).getKind() != TypeKind.WILDCARD
            // The declared lower bound of the type parameter can exclude the proper subtypes of
            // the type argument, as for `@Covariant(0) interface Box<@Tainted E extends @Tainted
            // Object>`.
            && !hasNoProperSubtype(
                typeArgs.get(i),
                i < typeParameters.size()
                    ? declaredLowerBoundAnnotations(typeParameters.get(i))
                    : null,
                search)) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * Returns true if the type arguments, including those of enclosing types, of every type that can
   * instantiate the type variable {@code typeVar} are fixed, so that the instantiations do not vary
   * in nested positions. That holds if an upper bound of {@code typeVar} is a final class whose
   * type arguments within the bound do not vary (see {@link #typeArgumentsHaveNoProperSubtype}).
   * Every instantiation then has the class of the bound and the type arguments of the bound. For
   * example, it holds for an upper bound {@code String} or {@code @Untainted Cell<@Tainted
   * String>}, where {@code final class Cell<T>} is not declared {@link
   * org.checkerframework.framework.qual.Covariant}, but not for an upper bound {@code Cell<?
   * extends @Tainted String>} or {@code Object}.
   *
   * <p>A type variable that is reached again within its own bound, as {@code X} in {@code X extends
   * Node<X>}, is conservatively treated as not having such instantiations. A true result is reused
   * for the rest of the search; see {@link ProperSubtypeSearch#withFixedTypeArguments}. The result
   * depends only on the type arguments within the upper bound of the type variable, which its
   * primary qualifiers do not affect.
   *
   * @param typeVar a type variable
   * @param search the state of the search by {@link #hasNoProperSubtype(AnnotatedTypeMirror)}
   * @return true if the type arguments of every type that can instantiate {@code typeVar} are fixed
   */
  private boolean hasInstantiationsWithFixedTypeArguments(
      AnnotatedTypeVariable typeVar, ProperSubtypeSearch search) {
    // A use of a type variable within its own bound can be a different object than typeVar, so
    // compare the elements of the type variables.
    Element typeVarElement = typeVar.getUnderlyingType().asElement();
    if (search.withFixedTypeArguments.contains(typeVarElement)) {
      return true;
    }
    if (!search.inProgress.add(typeVarElement)) {
      return false;
    }
    try {
      AnnotatedDeclaredType finalBound = finalUpperBound(typeVar);
      if (finalBound != null && typeArgumentsHaveNoProperSubtype(finalBound, search)) {
        search.withFixedTypeArguments.add(typeVarElement);
        return true;
      }
      return false;
    } finally {
      search.inProgress.remove(typeVarElement);
    }
  }

  /**
   * Returns the upper bound of {@code typeVar} that is a final class, or null if there is none. If
   * the upper bound is another type variable, this method uses the upper bound of that one. If the
   * upper bound is an intersection, at most one of its bounds is a class.
   *
   * @param typeVar a type variable
   * @return the upper bound of {@code typeVar} that is a final class, or null if there is none
   */
  private static @Nullable AnnotatedDeclaredType finalUpperBound(AnnotatedTypeVariable typeVar) {
    AnnotatedTypeMirror upperBound = typeVar.getUpperBound();
    // Java forbids cyclic type variable bounds, so this loop terminates.
    while (upperBound.getKind() == TypeKind.TYPEVAR) {
      upperBound = ((AnnotatedTypeVariable) upperBound).getUpperBound();
    }
    List<? extends AnnotatedTypeMirror> bounds =
        upperBound.getKind() == TypeKind.INTERSECTION
            ? ((AnnotatedIntersectionType) upperBound).getBounds()
            : Collections.singletonList(upperBound);
    for (AnnotatedTypeMirror bound : bounds) {
      if (bound.getKind() == TypeKind.DECLARED) {
        AnnotatedDeclaredType declaredBound = (AnnotatedDeclaredType) bound;
        Element boundElement = declaredBound.getUnderlyingType().asElement();
        if (boundElement.getModifiers().contains(Modifier.FINAL)) {
          return declaredBound;
        }
      }
    }
    return null;
  }

  /**
   * Returns true if {@code wildcard} has no explicit lower bound and its upper bound has no proper
   * subtype, so that every wildcard that it contains and that has the same Java type is the same as
   * {@code wildcard}. For example, in the Tainting Checker, {@code ? extends @Untainted String} has
   * no proper subtype, but {@code ? extends @Tainted String} and {@code ? super @Untainted String}
   * do.
   *
   * @param wildcard a wildcard type argument
   * @param search the state of the search by {@link #hasNoProperSubtype(AnnotatedTypeMirror)}
   * @return true if {@code wildcard} has no explicit lower bound and its upper bound has no proper
   *     subtype
   */
  private boolean isWildcardWithNoProperSubtype(
      AnnotatedWildcardType wildcard, ProperSubtypeSearch search) {
    if (wildcard.getUnderlyingType().getSuperBound() != null) {
      return false;
    }
    // The upper bound of a wildcard can contain the wildcard itself.
    if (!search.inProgress.add(wildcard)) {
      return false;
    }
    try {
      return hasNoProperSubtype(wildcard.getExtendsBound(), null, search);
    } finally {
      search.inProgress.remove(wildcard);
    }
  }

  /**
   * Returns the primary qualifiers of the declared lower bound of {@code typeParameter}, as for
   * {@code @Tainted} in {@code class Exact<@Tainted T extends @Tainted Object>}.
   *
   * @param typeParameter the element of a type parameter
   * @return the primary qualifiers of the declared lower bound of {@code typeParameter}, or null if
   *     they are unknown
   */
  private @Nullable AnnotationMirrorSet declaredLowerBoundAnnotations(Element typeParameter) {
    AnnotatedTypeMirror declaredType = atypeFactory.getAnnotatedType(typeParameter);
    if (declaredType.getKind() != TypeKind.TYPEVAR) {
      return null;
    }
    return ((AnnotatedTypeVariable) declaredType).getLowerBound().getPrimaryAnnotations();
  }

  /**
   * Returns a primary lower bound for {@link #hasNoProperSubtype(AnnotatedTypeMirror,
   * AnnotationMirrorSet)} that is {@code lowerBound} in every hierarchy except those of {@code
   * tops}, where it is the top qualifier. A type has no proper subtype in such a hierarchy whose
   * primary qualifier is a supertype of the top qualifier.
   *
   * @param lowerBound a lower bound on primary qualifiers, or null to use the bottom qualifiers
   * @param tops the top qualifiers of the hierarchies in which to use the top qualifier
   * @return {@code lowerBound}, with the top qualifier in the hierarchies of {@code tops}
   */
  private @Nullable AnnotationMirrorSet withTopsInHierarchies(
      @Nullable AnnotationMirrorSet lowerBound, AnnotationMirrorSet tops) {
    if (tops.isEmpty()) {
      return lowerBound;
    }
    AnnotationMirrorSet result = new AnnotationMirrorSet(tops);
    if (lowerBound != null) {
      for (AnnotationMirror anno : lowerBound) {
        if (qualHierarchy.findAnnotationInSameHierarchy(tops, anno) == null) {
          result.add(anno);
        }
      }
    }
    return result;
  }

  /**
   * Returns true if {@code exprBound} is a subtype of {@code castTypeAsExprBound}, except that this
   * method compares a fixed type argument by its qualifiers only.
   *
   * <p>A type argument of {@code castTypeAsExprBound} is <em>fixed</em> if it is neither a type
   * variable nor a wildcard, but the corresponding type argument of {@code exprBound} is one. In a
   * checked cast, the declaration of the class of the cast type determines a fixed type argument.
   * For example, in a cast from {@code Comparable<T>} to {@code Integer}, the type argument of
   * {@code Comparable<Integer>} is fixed, because {@code Integer} implements {@code
   * Comparable<Integer>}. Because the run-time check of the cast verifies the class of the value,
   * it verifies each fixed type argument. So, this method returns false for a fixed type argument
   * only if its qualifiers are not within the bounds of the type variable or wildcard, as in a cast
   * from {@code Collection<@Nullable E>} to a class that implements {@code Collection<@NonNull
   * String>}.
   *
   * <p>{@link TypeHierarchy#isSubtype} cannot compare a fixed type argument, because it requires
   * the Java type of its first argument to be a subtype of the Java type of its second argument. A
   * type argument that is declared {@link org.checkerframework.framework.qual.Covariant} is
   * compared by subtyping, so it is not treated as fixed if the upper bound of the type variable or
   * wildcard is a subtype of its erasure, as for {@code View<? extends List<String>>} and {@code
   * View<List<String>>}.
   *
   * @param exprBound the type of a casted expression, or a bound of it if it is an intersection
   * @param castTypeAsExprBound the supertype of the cast type that has the same erasure as {@code
   *     exprBound}
   * @return true if {@code exprBound} is a subtype of {@code castTypeAsExprBound}, comparing each
   *     fixed type argument by its qualifiers only
   */
  private boolean isSubtypeWithFixedTypeArguments(
      AnnotatedTypeMirror exprBound, AnnotatedTypeMirror castTypeAsExprBound) {
    AnnotatedTypeMirror castSupertype = castTypeAsExprBound.deepCopy();
    AnnotatedTypeMirror exprComponent = exprBound;
    AnnotatedTypeMirror castComponent = castSupertype;
    while (exprComponent.getKind() == TypeKind.ARRAY && castComponent.getKind() == TypeKind.ARRAY) {
      exprComponent = ((AnnotatedArrayType) exprComponent).getComponentType();
      castComponent = ((AnnotatedArrayType) castComponent).getComponentType();
    }
    if (exprComponent.getKind() == TypeKind.DECLARED
        && castComponent.getKind() == TypeKind.DECLARED) {
      AnnotatedDeclaredType exprDeclared = (AnnotatedDeclaredType) exprComponent;
      AnnotatedDeclaredType castDeclared = (AnnotatedDeclaredType) castComponent;
      Set<Integer> fixedIndexes = fixedTypeArgumentIndexes(exprDeclared, castDeclared);
      if (!fixedIndexes.isEmpty()) {
        List<AnnotatedTypeMirror> exprArgs = exprDeclared.getTypeArguments();
        List<AnnotatedTypeMirror> castArgs = new ArrayList<>(castDeclared.getTypeArguments());
        for (int i : fixedIndexes) {
          AnnotatedTypeMirror exprArg = exprArgs.get(i);
          AnnotatedTypeMirror castArg = castArgs.get(i);
          if (!typeHierarchy.isSubtypeShallowEffective(castArg, exprArg)
              || !typeHierarchy.isSubtypeShallowEffective(
                  AnnotatedTypes.findEffectiveLowerBoundAnnotations(qualHierarchy, exprArg),
                  castArg)) {
            return false;
          }
          // The call to `isSubtype` below compares exprArg with itself.
          castArgs.set(i, exprArg);
        }
        castDeclared.setTypeArguments(castArgs);
      }
    }
    return typeHierarchy.isSubtype(exprBound, castSupertype);
  }

  /**
   * Returns the indexes of the fixed type arguments of {@code castSuper}; see {@link
   * #isSubtypeWithFixedTypeArguments}. Returns the empty set if the two types have different
   * numbers of type arguments, as when one of them is raw.
   *
   * @param exprSuper the type of the casted expression, viewed as an instance of the class of
   *     {@code castSuper}
   * @param castSuper a supertype of the type of the cast, or that type itself
   * @return the indexes of the fixed type arguments of {@code castSuper}
   */
  private Set<Integer> fixedTypeArgumentIndexes(
      AnnotatedDeclaredType exprSuper, AnnotatedDeclaredType castSuper) {
    List<AnnotatedTypeMirror> exprArgs = exprSuper.getTypeArguments();
    List<AnnotatedTypeMirror> castArgs = castSuper.getTypeArguments();
    if (exprArgs.size() != castArgs.size()) {
      return Collections.emptySet();
    }
    List<Integer> covariantIndexes = typeHierarchy.getCovariantArgIndexes(castSuper);
    Set<Integer> result = new HashSet<>();
    for (int i = 0; i < castArgs.size(); i++) {
      AnnotatedTypeMirror exprArg = exprArgs.get(i);
      AnnotatedTypeMirror castArg = castArgs.get(i);
      if (!isTypeVariableOrWildcard(exprArg) || isTypeVariableOrWildcard(castArg)) {
        continue;
      }
      if (covariantIndexes.contains(i)) {
        AnnotatedTypeMirror exprUpper = exprArg;
        while (exprUpper.getKind() == TypeKind.WILDCARD) {
          exprUpper = ((AnnotatedWildcardType) exprUpper).getExtendsBound();
        }
        if (types.isSubtype(
            exprUpper.getUnderlyingType(), types.erasure(castArg.getUnderlyingType()))) {
          // TypeHierarchy#isSubtype can compare the covariant type arguments.
          continue;
        }
      }
      result.add(i);
    }
    return result;
  }

  /**
   * Returns the indexes of the fixed type arguments (see {@link #fixedTypeArgumentIndexes}) of
   * {@code castType} viewed as an instance of the class of {@code exprSuper}.
   *
   * @param castType the innermost component type of the type of a cast
   * @param exprSuper the innermost component type of the casted expression, viewed as an instance
   *     of a supertype of the class of {@code castType}; a declared type
   * @return the indexes of the fixed type arguments of {@code castType} viewed as an instance of
   *     the class of {@code exprSuper}
   */
  private Set<Integer> fixedCastTypeArgumentIndexes(
      AnnotatedTypeMirror castType, AnnotatedTypeMirror exprSuper) {
    AnnotatedDeclaredType exprDeclared = (AnnotatedDeclaredType) exprSuper;
    return fixedTypeArgumentIndexes(
        exprDeclared, AnnotatedTypes.castedAsSuper(atypeFactory, castType, exprDeclared));
  }

  /**
   * Returns true if {@code type} is a type variable or a wildcard.
   *
   * @param type a type
   * @return true if {@code type} is a type variable or a wildcard
   */
  private static boolean isTypeVariableOrWildcard(AnnotatedTypeMirror type) {
    return type.getKind() == TypeKind.TYPEVAR || type.getKind() == TypeKind.WILDCARD;
  }

  /**
   * Returns true if the supertype of {@code subtype} whose class is that of {@code supertype} is
   * raw. Such a supertype determines no type argument.
   *
   * <p>For example, {@code isRawProjection("class RawChild extends ArrayList", "List<E>") => true}.
   *
   * @param subtype a Java type whose erasure is a subtype of the erasure of {@code supertype}
   * @param supertype a declared type
   * @return true if the supertype of {@code subtype} whose class is that of {@code supertype} is
   *     raw or does not exist
   */
  private boolean isRawProjection(TypeMirror subtype, TypeMirror supertype) {
    Type projection =
        (Type) TypesUtils.asSuper(subtype, supertype, atypeFactory.getProcessingEnv());
    return projection == null || projection.isRaw();
  }

  /**
   * Returns true if {@code type} contains an occurrence of {@code typeParameter} whose primary
   * annotations are those of {@code typeParameter}. An occurrence such as {@code @Nullable T}
   * overwrites the qualifier of the type argument for {@code T}, so it does not determine that
   * qualifier. Neither does an occurrence within a type argument of {@code java.lang.Class} that
   * {@link TypeHierarchy#isSubtype} compares by subtyping, which ignores it, as {@code T} in {@code
   * interface ClassOnly<T> extends View<Class<T>>}, where the type parameter of {@code View} is
   * declared {@link org.checkerframework.framework.qual.Covariant}. (An occurrence within an
   * invariant type argument does determine the qualifier, as {@code T} in {@code interface
   * ClassChild<T> extends Shared<Class<T>>}, where the type parameter of {@code Shared} is
   * invariant: {@link TypeHierarchy#isSubtype} compares such a type argument by structural
   * equality, which compares the type argument of {@code Class}.) An occurrence within the
   * enclosing type of a type that appears within a type argument, as {@code T} in the second type
   * argument of {@code interface W<T> extends V<@NonNull T, Outer<T>.Inner>}, does count: {@link
   * TypeHierarchy#isSubtype} does not compare the type arguments of such an enclosing type, but
   * {@link #areNestedEnclosingTypeArgumentsCompatible} does, unless the enclosing type is within a
   * type argument of {@code java.lang.Class}. (Such an occurrence can also <em>determine</em> a
   * covariant type argument; see {@link #collectDeterminedTypeVariables}.) Any other occurrence
   * within a wildcard that {@link TypeHierarchy#isSubtype} compares by structural equality, which
   * compares only the erasure of the wildcard's upper bound, does not determine the qualifier,
   * unless the upper bound is the type parameter itself or an array of it, as in {@code interface
   * UpperBoundChild<T> extends Shared<List<? extends T>>} or {@code interface
   * ArrayUpperBoundChild<T> extends Shared<List<? extends T[]>>}, and {@code typeArg} is its own
   * erasure. The bounds of type variables are not searched.
   *
   * @param type an annotated type, such as a supertype of a generic class
   * @param typeParameter a type parameter of the generic class
   * @param typeArg the type argument for {@code typeParameter} in the type of the cast
   * @return true if {@code type} contains an occurrence of {@code typeParameter} that preserves the
   *     qualifiers of its type argument
   */
  private boolean containsQualifierPreservingOccurrence(
      AnnotatedTypeMirror type, AnnotatedTypeVariable typeParameter, AnnotatedTypeMirror typeArg) {
    return containsQualifierPreservingOccurrence(type, typeParameter, typeArg, false);
  }

  /**
   * Returns true if {@code type} contains an occurrence of {@code typeParameter} that {@link
   * #containsQualifierPreservingOccurrence(AnnotatedTypeMirror, AnnotatedTypeVariable,
   * AnnotatedTypeMirror)} counts, where {@code type} can be a type argument of a supertype of a
   * generic class rather than the supertype itself.
   *
   * @param type an annotated type, such as a type argument of a supertype of a generic class
   * @param typeParameter a type parameter of the generic class
   * @param typeArg the type argument for {@code typeParameter} in the type of the cast
   * @param byStructuralEquality true if {@link TypeHierarchy#isSubtype} compares {@code type} by
   *     structural equality, because it is an invariant type argument that is not a wildcard
   * @return true if {@code type} contains an occurrence of {@code typeParameter} that preserves the
   *     qualifiers of its type argument
   */
  private boolean containsQualifierPreservingOccurrence(
      AnnotatedTypeMirror type,
      AnnotatedTypeVariable typeParameter,
      AnnotatedTypeMirror typeArg,
      boolean byStructuralEquality) {
    return containsQualifierPreservingOccurrence(
        type, typeParameter, typeArg, byStructuralEquality, true);
  }

  /**
   * Returns true if {@code type} contains an occurrence of {@code typeParameter} that {@link
   * #containsQualifierPreservingOccurrence(AnnotatedTypeMirror, AnnotatedTypeVariable,
   * AnnotatedTypeMirror, boolean)} counts, optionally ignoring every occurrence within a type
   * argument of {@code java.lang.Class}.
   *
   * @param type an annotated type, such as a type argument of a supertype of a generic class
   * @param typeParameter a type parameter of the generic class
   * @param typeArg the type argument for {@code typeParameter} in the type of the cast
   * @param byStructuralEquality true if {@link TypeHierarchy#isSubtype} compares {@code type} by
   *     structural equality, because it is an invariant type argument that is not a wildcard
   * @param searchClass false to ignore an occurrence within a type argument of {@code
   *     java.lang.Class} even if structural equality compares it
   * @return true if {@code type} contains an occurrence of {@code typeParameter} that preserves the
   *     qualifiers of its type argument
   */
  private boolean containsQualifierPreservingOccurrence(
      AnnotatedTypeMirror type,
      AnnotatedTypeVariable typeParameter,
      AnnotatedTypeMirror typeArg,
      boolean byStructuralEquality,
      boolean searchClass) {
    TypeMirror typeArgTM = typeArg.getUnderlyingType();
    boolean typeArgIsErased =
        typeArg.getKind() != TypeKind.WILDCARD
            && types.isSameType(typeArgTM, types.erasure(typeArgTM));
    return containsQualifierPreservingOccurrence(
        type,
        typeParameter,
        typeArgIsErased,
        true,
        byStructuralEquality,
        searchClass,
        Collections.newSetFromMap(new IdentityHashMap<>()));
  }

  /**
   * Implements {@link #containsQualifierPreservingOccurrence(AnnotatedTypeMirror,
   * AnnotatedTypeVariable, AnnotatedTypeMirror)}. A type can be cyclic: for example, the type
   * argument of the raw type {@code Raw}, where {@code class Raw<T extends Raw>}, is a wildcard
   * whose bound is {@code Raw} again. So this method does not search a type that it has already
   * searched or is searching. The result for such a type is false, because the search that visited
   * the type first finds any occurrence within it.
   *
   * @param type an annotated type, such as a supertype of a generic class
   * @param typeParameter a type parameter of the generic class
   * @param typeArgIsErased true if the type argument for {@code typeParameter} is its own erasure,
   *     such as {@code String} but not {@code List<String>}
   * @param searchEnclosingType true if {@code type} is not within a type argument of {@code
   *     java.lang.Class}, so that the cast check compares the type arguments of its enclosing type
   * @param byStructuralEquality true if {@link TypeHierarchy#isSubtype} compares {@code type} by
   *     structural equality, because it is within an invariant type argument that is not a
   *     wildcard, or within an array component if array components are invariant
   * @param searchClass false to ignore an occurrence within a type argument of {@code
   *     java.lang.Class} even if structural equality compares it
   * @param visited the types that have been searched or are being searched, compared by reference
   *     equality
   * @return true if {@code type} contains an occurrence of {@code typeParameter} that preserves the
   *     qualifiers of its type argument
   */
  private boolean containsQualifierPreservingOccurrence(
      AnnotatedTypeMirror type,
      AnnotatedTypeVariable typeParameter,
      boolean typeArgIsErased,
      boolean searchEnclosingType,
      boolean byStructuralEquality,
      boolean searchClass,
      Set<AnnotatedTypeMirror> visited) {
    if (!visited.add(type)) {
      return false;
    }
    switch (type.getKind()) {
      case TYPEVAR -> {
        return types.isSameType(type.getUnderlyingType(), typeParameter.getUnderlyingType())
            && AnnotationUtils.areSame(
                type.getPrimaryAnnotations(), typeParameter.getPrimaryAnnotations());
      }
      case DECLARED -> {
        AnnotatedDeclaredType declaredType = (AnnotatedDeclaredType) type;
        AnnotatedDeclaredType enclosingType = declaredType.getEnclosingType();
        // The cast check compares the type arguments of an enclosing type, including one of a type
        // within a type argument (see areNestedEnclosingTypeArgumentsCompatible).  It compares them
        // by subtyping, even if `type` is compared by structural equality.
        if (searchEnclosingType
            && enclosingType != null
            && containsQualifierPreservingOccurrence(
                enclosingType, typeParameter, typeArgIsErased, true, false, searchClass, visited)) {
          return true;
        }
        // Subtyping ignores the type arguments of java.lang.Class, so an occurrence within one
        // does not determine the qualifier of the type argument.  Structural equality compares
        // them.
        if (!(byStructuralEquality && searchClass)
            && TypesUtils.isClass(declaredType.getUnderlyingType())) {
          return false;
        }
        List<AnnotatedTypeMirror> typeArgs = declaredType.getTypeArguments();
        List<Integer> covariantIndexes =
            byStructuralEquality
                ? Collections.emptyList()
                : typeHierarchy.getCovariantArgIndexes(declaredType);
        // areNestedEnclosingTypeArgumentsCompatible does not examine the type arguments of Class.
        boolean searchArgEnclosingType =
            searchEnclosingType && !TypesUtils.isClass(declaredType.getUnderlyingType());
        for (int i = 0; i < typeArgs.size(); i++) {
          AnnotatedTypeMirror typeArg = typeArgs.get(i);
          // TypeHierarchy#isSubtype compares an invariant type argument that is not a wildcard by
          // structural equality.
          boolean typeArgByStructuralEquality =
              byStructuralEquality
                  || (typeArg.getKind() != TypeKind.WILDCARD && !covariantIndexes.contains(i));
          if (containsQualifierPreservingOccurrence(
              typeArg,
              typeParameter,
              typeArgIsErased,
              searchArgEnclosingType,
              typeArgByStructuralEquality,
              searchClass,
              visited)) {
            return true;
          }
        }
        return false;
      }
      case ARRAY -> {
        return containsQualifierPreservingOccurrence(
            ((AnnotatedArrayType) type).getComponentType(),
            typeParameter,
            typeArgIsErased,
            searchEnclosingType,
            byStructuralEquality || typeHierarchy.hasInvariantArrayComponents(),
            searchClass,
            visited);
      }
      case WILDCARD -> {
        AnnotatedWildcardType wildcard = (AnnotatedWildcardType) type;
        if (byStructuralEquality
            && !(typeArgIsErased
                && AnnotatedTypes.innermostComponentType(wildcard.getExtendsBound()).getKind()
                    == TypeKind.TYPEVAR)) {
          // Structural equality compares only the erasures of the upper bounds of two wildcards.
          // However, areNestedEnclosingTypeArgumentsCompatible compares the enclosing types within
          // both bounds.
          return searchEnclosingType
              && (enclosingTypeContainsQualifierPreservingOccurrence(
                      wildcard.getExtendsBound(),
                      typeParameter,
                      typeArgIsErased,
                      searchClass,
                      visited)
                  || enclosingTypeContainsQualifierPreservingOccurrence(
                      wildcard.getSuperBound(),
                      typeParameter,
                      typeArgIsErased,
                      searchClass,
                      visited));
        }
        return containsQualifierPreservingOccurrence(
                wildcard.getExtendsBound(),
                typeParameter,
                typeArgIsErased,
                searchEnclosingType,
                byStructuralEquality,
                searchClass,
                visited)
            || (!byStructuralEquality
                && containsQualifierPreservingOccurrence(
                    wildcard.getSuperBound(),
                    typeParameter,
                    typeArgIsErased,
                    searchEnclosingType,
                    false,
                    searchClass,
                    visited));
      }
      default -> {
        return false;
      }
    }
  }

  /**
   * Returns true if the enclosing type of {@code type}, or of a type within {@code type} but not
   * within a type argument of {@code java.lang.Class}, contains an occurrence of {@code
   * typeParameter} that {@link #containsQualifierPreservingOccurrence(AnnotatedTypeMirror,
   * AnnotatedTypeVariable, AnnotatedTypeMirror)} counts. For example, returns true for {@code
   * Outer<T>.Inner} and {@code List<Outer<T>.Inner>}, but not for {@code List<T>}.
   *
   * @param type an annotated type, such as a bound of a wildcard
   * @param typeParameter a type parameter of a generic class
   * @param typeArgIsErased true if the type argument for {@code typeParameter} is its own erasure
   * @param searchClass false to ignore an occurrence within a type argument of {@code
   *     java.lang.Class} within the enclosing type even if structural equality compares it
   * @param visited the types that have been searched or are being searched, compared by reference
   *     equality
   * @return true if an enclosing type within {@code type} contains an occurrence of {@code
   *     typeParameter} that preserves the qualifiers of its type argument
   */
  private boolean enclosingTypeContainsQualifierPreservingOccurrence(
      AnnotatedTypeMirror type,
      AnnotatedTypeVariable typeParameter,
      boolean typeArgIsErased,
      boolean searchClass,
      Set<AnnotatedTypeMirror> visited) {
    if (!visited.add(type)) {
      return false;
    }
    switch (type.getKind()) {
      case DECLARED -> {
        AnnotatedDeclaredType declaredType = (AnnotatedDeclaredType) type;
        if (TypesUtils.isClass(declaredType.getUnderlyingType())) {
          return false;
        }
        AnnotatedDeclaredType enclosingType = declaredType.getEnclosingType();
        if (enclosingType != null
            && containsQualifierPreservingOccurrence(
                enclosingType, typeParameter, typeArgIsErased, true, false, searchClass, visited)) {
          return true;
        }
        for (AnnotatedTypeMirror typeArg : declaredType.getTypeArguments()) {
          if (enclosingTypeContainsQualifierPreservingOccurrence(
              typeArg, typeParameter, typeArgIsErased, searchClass, visited)) {
            return true;
          }
        }
        return false;
      }
      case ARRAY -> {
        return enclosingTypeContainsQualifierPreservingOccurrence(
            ((AnnotatedArrayType) type).getComponentType(),
            typeParameter,
            typeArgIsErased,
            searchClass,
            visited);
      }
      case WILDCARD -> {
        AnnotatedWildcardType wildcard = (AnnotatedWildcardType) type;
        return enclosingTypeContainsQualifierPreservingOccurrence(
                wildcard.getExtendsBound(), typeParameter, typeArgIsErased, searchClass, visited)
            || enclosingTypeContainsQualifierPreservingOccurrence(
                wildcard.getSuperBound(), typeParameter, typeArgIsErased, searchClass, visited);
      }
      default -> {
        return false;
      }
    }
  }

  /**
   * Returns true if every unchecked type argument of {@code castType} contains (JLS 4.5.1) every
   * type that its type parameter permits. Only a wildcard can: its upper bound must permit every
   * qualifier that the type parameter's upper bound permits (see {@link
   * #upperBoundPermitsAllQualifiers}), and its lower bound must be a subtype of the type
   * parameter's lower bound, qualifiers included.
   *
   * <p>The type arguments of {@code castType} include those of its enclosing types, such as the
   * type argument of {@code Outer<?>} in {@code Outer<?>.Inner}.
   *
   * <p>A type argument of {@code castType} is <em>unchecked</em> if the run-time check of the cast,
   * which verifies only the class of the value, does not verify it, even given that the value has
   * Java type {@code exprTM}. A cast that is checked in the sense of JLS 5.1.6.2 can still have
   * unchecked type arguments: in a cast from {@code Object} to {@code List<?>}, the type argument
   * of {@code List} is unchecked.
   *
   * <p>If {@code exprTM} is an intersection, a type argument is checked if some bound of {@code
   * exprTM} checks it; otherwise, it is checked if {@code exprTM} checks it. A raw type checks no
   * type argument, and neither does a raw supertype of {@code S}, such as the supertype {@code
   * ArrayList} of {@code class RawChild extends ArrayList}. A non-raw type {@code S} checks a type
   * argument of {@code castType} if:
   *
   * <ul>
   *   <li>the erasure of {@code S} is a subtype of the erasure of {@code castType}, and the
   *       supertype of {@code S} whose class is that of {@code castType} is not raw, or
   *   <li>its type parameter appears in the supertype of the generic class of {@code castType} that
   *       has the same erasure as {@code S}. For example, in a cast from {@code Collection<String>}
   *       to {@code List<?>}, the type argument of {@code List} is checked, because the supertype
   *       of {@code List<E>} that has the same erasure as {@code Collection<String>} is {@code
   *       Collection<E>}. In a cast from {@code Object} or {@code Runnable} to {@code List<?>}, it
   *       is unchecked.
   *   <li>the Java types are unrelated (a sidecast), and its type parameter appears in a generic
   *       supertype G of the generic class of {@code castType} such that the erasure of {@code S}
   *       is a subtype of the erasure of G. A class has only one parameterization of G, so {@code
   *       S} determines the type argument. For example, if {@code A<T>} and {@code B<T>} both
   *       extend {@code Iterable<T>}, then in a cast from {@code A<String>} to {@code B<?>}, the
   *       type argument of {@code B} is checked. {@link #isSidecastSafeIncludingTypeArguments}
   *       compares such type arguments. G does not count if {@link
   *       #isSidecastSafeIncludingTypeArguments} skips its comparison because the Java type of
   *       {@code S} viewed as G is not a subtype of that of {@code castType} viewed as G, as in a
   *       cast from {@code A<? extends CharSequence>} to {@code B<String>}.
   * </ul>
   *
   * <p>In the last two cases, the type parameter must appear in the supertype without an annotation
   * that overwrites the qualifier of its type argument. For example, if {@code B<T>} extends {@code
   * Shared<@Nullable T>}, then {@code Shared<@Nullable T>} does not determine the qualifier of the
   * type argument of {@code B}, so in a cast from {@code Shared<@Nullable String>} to {@code
   * B<@NonNull String>}, the type argument of {@code B} is unchecked.
   *
   * <p>For example, a cast from {@code Object} or from a raw {@code List} to {@code List<?
   * extends @NonNull Object>} is unsafe. A cast from the null type has no unchecked type argument.
   *
   * <p>A type variable {@code exprTM}, including the component type of an array {@code exprTM},
   * stands for its upper bound. For example, if {@code exprTM} is {@code T[]} where {@code T
   * extends Serializable & Collection<String>}, then {@code Collection<String>} checks the type
   * argument of {@code ArrayList<String>[]}.
   *
   * <p>If {@code castType} or an array component of {@code castType} is an array that corresponds
   * to a non-array in {@code exprTM}, then {@code exprTM} determines nothing about the components
   * of that array. For example, {@code String[]} corresponds to {@code Object} in a cast from
   * {@code Object} to {@code String[]}, and the {@code String[]} component corresponds to {@code
   * Object} in a cast from {@code Object[]} to {@code String[][]}; in each, {@code exprTM}
   * determines nothing about the {@code String} elements. The qualifiers of those components must
   * permit every value of their type, and those components must not have a qualifier parameter,
   * whose qualifier is invariant.
   *
   * @param castType an annotated type that an expression is cast to, without capture conversion
   * @param exprTM the Java type of the expression, which can be an intersection
   * @return true if every unchecked type argument of {@code castType} contains every type that its
   *     type parameter permits, and the qualifiers of every component of an array (either {@code
   *     castType} or an array component of {@code castType}) that corresponds to a non-array in
   *     {@code exprTM} permit every value of their type
   */
  private boolean uncheckedTypeArgumentsContainAllPermittedTypes(
      AnnotatedTypeMirror castType, TypeMirror exprTM) {
    // Java forbids cyclic type variable bounds, so this loop terminates.
    while (exprTM.getKind() == TypeKind.TYPEVAR) {
      exprTM = ((TypeVariable) exprTM).getUpperBound();
    }
    if (exprTM.getKind() == TypeKind.NULL) {
      // The only value of the null type is null, which has every type argument and no elements.
      return true;
    }
    switch (castType.getKind()) {
      case ARRAY -> {
        AnnotatedTypeMirror castComponent = ((AnnotatedArrayType) castType).getComponentType();
        if (exprTM.getKind() == TypeKind.ARRAY) {
          return uncheckedTypeArgumentsContainAllPermittedTypes(
              castComponent, ((ArrayType) exprTM).getComponentType());
        }
        // exprTM is not an array.  For a castType such as String[] in a cast from Object, or for a
        // nested array component such as the String[] component of a cast from Object[] to
        // String[][] or the List<?>[] component of a cast from Object[] to List<?>[][], the
        // run-time check verifies only the class of the array, so its components (the String
        // elements) can have any qualifiers within the bounds of their type.  castComponent must
        // permit all of them, and so must any type arguments or array components within
        // castComponent, none of which exprTM determines.  A non-array exprTM, such as Object,
        // determines nothing about the components of the array.
        AnnotationMirrorSet declarationBounds =
            atypeFactory.getTypeDeclarationBounds(castComponent.getUnderlyingType());
        for (AnnotationMirror top : atypeFactory.getQualifierParameterHierarchies(castComponent)) {
          // In a hierarchy in which castComponent has a qualifier parameter, its qualifier is
          // invariant, so no qualifier permits every value of its type.  For example, an Object
          // that holds an @Untainted Buffer[] cannot safely be cast to @Tainted Buffer[] if Buffer
          // has a qualifier parameter.  The exception is a declaration bound that is the bottom
          // qualifier, as for `@Untainted @HasQualifierParameter(Tainted.class) class Fixed`:
          // every use of the class has that qualifier, so the cast is safe if castComponent has it
          // too.  A bound above the bottom qualifier permits values whose qualifier is below it.
          AnnotationMirror bound = qualHierarchy.findAnnotationInHierarchy(declarationBounds, top);
          AnnotationMirror castQualifier = castComponent.getPrimaryAnnotationInHierarchy(top);
          if (bound == null
              || castQualifier == null
              || !AnnotationUtils.areSame(bound, castQualifier)
              || !AnnotationUtils.areSame(bound, qualHierarchy.getBottomAnnotation(top))) {
            return false;
          }
        }
        for (AnnotationMirror bound : declarationBounds) {
          if (!typeHierarchy.isSubtypeShallowEffective(bound, castComponent)) {
            return false;
          }
        }
        return uncheckedTypeArgumentsContainAllPermittedTypes(
            castComponent, TypesUtils.getObjectTypeMirror(atypeFactory.getProcessingEnv()));
      }
      case DECLARED -> {
        // handled below
      }
      default -> {
        return true;
      }
    }

    AnnotatedDeclaredType castDeclaredType = (AnnotatedDeclaredType) castType;
    if (castDeclaredType.isUnderlyingTypeRaw()) {
      return true;
    }
    List<? extends TypeMirror> exprBoundTMs =
        exprTM.getKind() == TypeKind.INTERSECTION
            ? ((IntersectionType) exprTM).getBounds()
            : Collections.singletonList(exprTM);
    DeclaredType castTM = castDeclaredType.getUnderlyingType();
    TypeElement castElement = (TypeElement) castTM.asElement();
    // The generic class of castType, such as List<E>.
    DeclaredType genericCastType = (DeclaredType) castElement.asType();
    // The supertypes of genericCastType whose type arguments a non-raw bound of exprTM determines,
    // such as Collection<E>.
    List<Type> determinedSupertypes = new ArrayList<>();
    for (TypeMirror exprBoundTM : exprBoundTMs) {
      if (((Type) exprBoundTM).isRaw()) {
        continue;
      }
      if (TypesUtils.isErasedSubtype(exprBoundTM, castTM, types)) {
        if (isRawProjection(exprBoundTM, castTM)) {
          // As for class RawChild extends ArrayList, the supertype of exprBoundTM whose class is
          // that of castType is raw, so it checks no type argument.
          continue;
        }
        // The supertype of exprBoundTM whose class is that of castType fixes every type argument,
        // so every type argument is checked.  isCastSafeIncludingElementTypes compared them,
        // including those of enclosing types.
        return true;
      }
      determinedSupertypes.addAll(determinedSupertypes(genericCastType, castTM, exprBoundTM));
    }
    // The generic class of castType, with the declared bounds of its type parameters.
    AnnotatedDeclaredType annotatedGenericCastType = atypeFactory.getAnnotatedType(castElement);
    // The annotated versions of determinedSupertypes, as supertypes of annotatedGenericCastType.
    List<AnnotatedDeclaredType> annotatedDeterminedSupertypes =
        new ArrayList<>(determinedSupertypes.size());
    for (Type determinedSupertype : determinedSupertypes) {
      annotatedDeterminedSupertypes.add(
          AnnotatedTypes.asSuper(
              atypeFactory,
              annotatedGenericCastType,
              atypeFactory.getAnnotatedType((TypeElement) determinedSupertype.asElement())));
    }
    // Examine the type arguments of castType and of each of its enclosing types, such as the type
    // argument of Outer<?> in Outer<?>.Inner.  genericLevel is the generic class of castLevel, with
    // the declared bounds of its type parameters.
    for (AnnotatedDeclaredType castLevel = castDeclaredType,
            genericLevel = annotatedGenericCastType;
        castLevel != null && genericLevel != null;
        castLevel = castLevel.getEnclosingType(), genericLevel = genericLevel.getEnclosingType()) {
      List<AnnotatedTypeMirror> typeArgs = castLevel.getTypeArguments();
      List<AnnotatedTypeMirror> typeParameters = genericLevel.getTypeArguments();
      if (typeArgs.size() != typeParameters.size()) {
        // castLevel is raw.
        continue;
      }
      for (int i = 0; i < typeParameters.size(); i++) {
        AnnotatedTypeVariable typeParameter = (AnnotatedTypeVariable) typeParameters.get(i);
        AnnotatedTypeMirror typeArg = typeArgs.get(i);
        if (annotatedDeterminedSupertypes.stream()
            .anyMatch(t -> containsQualifierPreservingOccurrence(t, typeParameter, typeArg))) {
          // The type parameter appears, without an annotation that overwrites the qualifier of
          // its type argument, in a supertype that a bound of exprTM determines.  So this type
          // argument is checked; isCastSafeIncludingElementTypes compared it with that bound.
          continue;
        }
        // The run-time check of a cast verifies only the class of the value, so in place of an
        // unchecked type argument, the value can have any type argument within the bounds of
        // its type parameter.  The type argument of castType must contain all of them.
        if (typeArg.getKind() != TypeKind.WILDCARD) {
          // Only a wildcard can contain every type within the bounds of a type parameter.
          return false;
        }
        AnnotatedWildcardType wildcard = (AnnotatedWildcardType) typeArg;
        if (!upperBoundPermitsAllQualifiers(
                wildcard.getExtendsBound(), typeParameter.getUpperBound())
            || !typeHierarchy.isSubtype(wildcard.getSuperBound(), typeParameter.getLowerBound())) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * Returns true if {@code wildcardBound} permits every qualifier that a type argument for a type
   * parameter whose upper bound is {@code typeParameterBound} can have.
   *
   * <p>If the Java type of {@code typeParameterBound} is a subtype of that of {@code
   * wildcardBound}, this method returns whether {@code typeParameterBound} is a subtype of {@code
   * wildcardBound}, qualifiers included.
   *
   * <p>Otherwise, {@link TypeHierarchy#isSubtype} cannot compare the two types. An example is the
   * bounds {@code List<String>} and {@code Object} of the wildcard and the type parameter in a cast
   * from {@code Shared<@Nullable List<String>>} to {@code B<? extends List<String>>}, where {@code
   * B<T>} extends {@code Shared<@Nullable T>}. The cast is checked, so the Java type of the type
   * argument is within {@code wildcardBound}, but its qualifiers are unknown. This method returns
   * true if the primary qualifiers of {@code wildcardBound} (of its lower bound, if it is a type
   * variable) are supertypes of those of {@code typeParameterBound}, and the type arguments and
   * array components of {@code wildcardBound} permit every qualifier.
   *
   * @param wildcardBound the upper bound of a wildcard that is an unchecked type argument of a cast
   *     type
   * @param typeParameterBound the upper bound of the type parameter that corresponds to the
   *     wildcard
   * @return true if {@code wildcardBound} permits every qualifier that a type argument for the type
   *     parameter can have
   */
  private boolean upperBoundPermitsAllQualifiers(
      AnnotatedTypeMirror wildcardBound, AnnotatedTypeMirror typeParameterBound) {
    // Test Java subtyping rather than subtyping of the erasures, because TypeHierarchy#isSubtype
    // throws an exception for some types that are related only by erasure, such as Comparable<T>
    // and Comparable<Integer>.
    if (types.isSubtype(
        typeParameterBound.getUnderlyingType(), wildcardBound.getUnderlyingType())) {
      return typeHierarchy.isSubtype(typeParameterBound, wildcardBound);
    }
    // A type variable permits only the qualifiers that every instantiation of it permits, which are
    // those that its lower bound permits.
    AnnotatedTypeMirror qualifierBound = wildcardBound;
    while (qualifierBound.getKind() == TypeKind.TYPEVAR) {
      qualifierBound = ((AnnotatedTypeVariable) qualifierBound).getLowerBound();
    }
    return typeHierarchy.isSubtypeShallowEffective(typeParameterBound, qualifierBound)
        && uncheckedTypeArgumentsContainAllPermittedTypes(
            wildcardBound, TypesUtils.getObjectTypeMirror(atypeFactory.getProcessingEnv()));
  }

  /**
   * Returns true if it is legal to cast the {@code exprType} to {@code castType}, a type with a
   * qualifier parameter.
   *
   * <p>If {@code exprType} has a qualifier parameter, the cast is legal if the qualifiers are
   * invariant. Otherwise, the cast is legal if the qualifier on both types is bottom.
   *
   * @param castType a type with a qualifier parameter
   * @param exprType type of the expression that is cast, which might or might not have a qualifier
   *     parameter
   * @param top the top qualifier of the hierarchy to check
   * @return true if casting the {@code exprType} to {@code castType}, a type with a qualifier
   *     parameter, is legal
   */
  private boolean isTypeCastSafeInvariant(
      AnnotatedTypeMirror castType, AnnotatedTypeMirror exprType, AnnotationMirror top) {
    return isTypeCastSafe(castType, exprType)
        && areQualifierParametersCompatible(castType, exprType, top);
  }

  /**
   * Returns true if the primary qualifiers of {@code exprType} and {@code castType} permit a cast
   * to {@code castType}, a type with a qualifier parameter, given that the qualifier of {@code
   * exprType} is a subtype of that of {@code castType}.
   *
   * <p>If {@code exprType} has a qualifier parameter, the qualifiers must be the same. Otherwise,
   * both qualifiers must be bottom.
   *
   * @param castType a type with a qualifier parameter
   * @param exprType the type of the expression that is cast, or a component of it, which might or
   *     might not have a qualifier parameter
   * @param top the top qualifier of the hierarchy to check
   * @return true if the primary qualifiers permit a cast from {@code exprType} to {@code castType}
   */
  private boolean areQualifierParametersCompatible(
      AnnotatedTypeMirror castType, AnnotatedTypeMirror exprType, AnnotationMirror top) {
    if (atypeFactory.hasQualifierParameterInHierarchy(exprType, top)) {
      // The caller checked that exprType is a subtype of castType, so just check the reverse to
      // check that the qualifiers are equivalent.
      return typeHierarchy.isSubtypeShallowEffective(castType, exprType, top);
    }
    AnnotationMirror castTypeAnno = castType.getAnnotationInHierarchy(top);
    AnnotationMirror exprTypeAnno = exprType.getAnnotationInHierarchy(top);
    // Otherwise the cast is unsafe, unless the qualifiers on both cast and expr are bottom.
    AnnotationMirror bottom = qualHierarchy.getBottomAnnotation(top);
    return AnnotationUtils.areSame(castTypeAnno, bottom)
        && AnnotationUtils.areSame(exprTypeAnno, bottom);
  }

  @Override
  public Void visitTypeCast(TypeCastTree tree, Void p) {
    // validate "tree" instead of "tree.getType()" to prevent duplicate errors.
    boolean valid = validateTypeOf(tree) && validateTypeOf(tree.getExpression());
    if (valid) {
      checkTypecastSafety(tree);
      checkTypecastRedundancy(tree);
    }
    if (atypeFactory.getDependentTypesHelper().hasDependentAnnotations()) {
      AnnotatedTypeMirror type = atypeFactory.getAnnotatedType(tree);
      atypeFactory.getDependentTypesHelper().checkTypeForErrorExpressions(type, tree.getType());
    }

    if (tree.getType() instanceof IntersectionTypeTree) {
      AnnotatedIntersectionType intersection =
          (AnnotatedIntersectionType) atypeFactory.getAnnotatedType(tree);
      checkExplicitAnnotationsOnIntersectionBounds(
          intersection, ((IntersectionTypeTree) tree.getType()).getBounds());
    }
    return super.visitTypeCast(tree, p);
  }

  @Override
  public Void visitInstanceOf(InstanceOfTree tree, Void p) {
    checkInstanceofSafety(tree);
    return super.visitInstanceOf(tree, p);
  }

  /**
   * Validates the reference type of {@code tree}, which is the type after {@code instanceof} or the
   * type of the binding variable of its type pattern. If the reference type is valid, reports an
   * {@code instanceof.unsafe} or {@code instanceof.pattern.unsafe} warning if it is not a safe cast
   * from the type that {@link #typeTestMatchedType} returns for the type of {@code tree}'s left
   * operand.
   *
   * <p>The reference type of an {@code instanceof} without a pattern is checked only if it is
   * explicitly annotated. In a hierarchy in which the type of a binding variable has a qualifier
   * parameter, the qualifiers must be invariant, as for a cast. A record pattern is checked by
   * {@link #checkRecordPatternTypeInference} and {@link #checkNestedTypePatterns} instead.
   *
   * <p>For example, in the Tainting Checker, if {@code o} is {@code @Tainted}, then this method
   * warns about both {@code o instanceof @Untainted String} and {@code o instanceof @Untainted
   * String s}, because the run-time test does not check that {@code o} is untainted.
   *
   * @param tree an instanceof expression
   */
  protected void checkInstanceofSafety(InstanceOfTree tree) {
    // An instanceof is unsafe, like a cast, if the run-time check does not establish the
    // qualifiers of the reference type.
    Tree patternTree = tree.getPattern();
    if (patternTree == null) {
      Tree refTypeTree = tree.getType();
      boolean valid = validateTypeOf(refTypeTree);
      // Only check a reference type that is explicitly annotated.  For a qualified parameterized
      // type such as "java.util.@A List<?>", the annotation is within the ParameterizedTypeTree.
      Tree unparameterizedRefTypeTree =
          refTypeTree instanceof ParameterizedTypeTree parameterizedTypeTree
              ? parameterizedTypeTree.getType()
              : refTypeTree;
      if (valid && unparameterizedRefTypeTree instanceof AnnotatedTypeTree) {
        AnnotatedTypeMirror refType = atypeFactory.getAnnotatedType(refTypeTree);
        AnnotatedTypeMirror expType = atypeFactory.getAnnotatedType(tree.getExpression());
        if (!isTypeCastSafe(refType, typeTestMatchedType(expType))) {
          checker.reportWarning(tree, "instanceof.unsafe", expType, refType);
        }
      }
    } else if (patternTree instanceof BindingPatternTree bindingPatternTree) {
      // For a binding pattern, the reference type is the declared type of the binding variable.
      VariableTree variableTree = bindingPatternTree.getVariable();
      boolean valid = validateTypeOf(variableTree);
      if (valid) {
        AnnotatedTypeMirror variableType = atypeFactory.getAnnotatedType(variableTree);
        AnnotatedTypeMirror expType = atypeFactory.getAnnotatedType(tree.getExpression());
        if (!isTypePatternSafe(variableType, typeTestMatchedType(expType))) {
          checker.reportWarning(tree, "instanceof.pattern.unsafe", expType, variableTree);
        }
      }
    } else {
      // A record pattern is checked by `checkRecordPatternTypeInference` and
      // `checkNestedTypePatterns`.
    }
  }

  @Override
  public Void visitCase(CaseTree tree, Void p) {
    ExpressionTree selector = null;
    // CaseUtils.getLabels returns the pattern of a pattern case label.
    for (Tree label : CaseUtils.getLabels(tree)) {
      if (label instanceof BindingPatternTree bindingPattern) {
        if (selector == null) {
          Tree switchTree = getCurrentPath().getParentPath().getLeaf();
          selector =
              switchTree instanceof SwitchExpressionTree switchExpressionTree
                  ? switchExpressionTree.getExpression()
                  : ((SwitchTree) switchTree).getExpression();
        }
        checkCaseLabelPattern(bindingPattern, selector);
      }
    }
    return super.visitCase(tree, p);
  }

  /**
   * Reports a {@code case.pattern.unsafe} warning if the type of the binding variable of {@code
   * bindingPattern} is not a safe downcast from the type that {@link #typeTestMatchedType} returns
   * for the type of {@code selector}.
   *
   * @param bindingPattern a type pattern that is a case label
   * @param selector the selector expression of the switch that contains {@code bindingPattern}
   */
  protected void checkCaseLabelPattern(BindingPatternTree bindingPattern, ExpressionTree selector) {
    VariableTree variableTree = bindingPattern.getVariable();
    AnnotatedTypeMirror variableType = atypeFactory.getAnnotatedType(variableTree);
    AnnotatedTypeMirror selectorType = atypeFactory.getAnnotatedType(selector);
    if (!isTypePatternSafe(variableType, typeTestMatchedType(selectorType))) {
      checker.reportWarning(bindingPattern, "case.pattern.unsafe", selectorType, variableTree);
    }
  }

  /**
   * Returns true if a type pattern whose binding variable has type {@code variableType} can safely
   * match a value of type {@code matchedType}. In a hierarchy in which {@code variableType} has a
   * qualifier parameter, the qualifiers must be invariant, as for a cast.
   *
   * @param variableType the type of the binding variable of a type pattern
   * @param matchedType the type of the values that the type pattern can match
   * @return true if a type pattern whose binding variable has type {@code variableType} can safely
   *     match a value of type {@code matchedType}
   */
  private boolean isTypePatternSafe(
      AnnotatedTypeMirror variableType, AnnotatedTypeMirror matchedType) {
    AnnotationMirrorSet tops = atypeFactory.getQualifierParameterHierarchies(variableType);
    if (tops.isEmpty()) {
      return isTypeCastSafe(variableType, matchedType);
    }
    for (AnnotationMirror top : tops) {
      if (!isTypeCastSafeInvariant(variableType, matchedType, top)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns the type of the values of {@code expType} that a run-time type test can match. The type
   * test is an instanceof, whose left operand has type {@code expType}; a type pattern in a case
   * label, whose switch selector has type {@code expType}; or a type pattern nested in a record
   * pattern, whose record component has type {@code expType}.
   *
   * <p>This implementation returns {@code expType} itself. A subclass overrides this method if the
   * type test rejects some values whatever their Java type; for example, none of an instanceof, a
   * type pattern in a case label, and a nested type pattern that is not unconditional matches null.
   *
   * @param expType the type of the value that a type test tests: an instanceof expression's left
   *     operand, a switch selector, or a record component
   * @return the type of the values of {@code expType} that the type test can match
   */
  protected AnnotatedTypeMirror typeTestMatchedType(AnnotatedTypeMirror expType) {
    return expType;
  }

  /**
   * Checks the type of the exception parameter. Subclasses should override {@link
   * #checkExceptionParameter} rather than this method to change the behavior of this check.
   */
  @Override
  public Void visitCatch(CatchTree tree, Void p) {
    checkExceptionParameter(tree);
    return super.visitCatch(tree, p);
  }

  /**
   * Checks the type of a thrown exception. Subclasses should override
   * checkThrownExpression(ThrowTree tree) rather than this method to change the behavior of this
   * check.
   */
  @Override
  public Void visitThrow(ThrowTree tree, Void p) {

    // boilerplate
    long startMillis = System.currentTimeMillis();
    Tree startSlowTypeCheckingTree = slowTypecheckingTree;

    checkThrownExpression(tree);
    Void result = super.visitThrow(tree, p);

    checkSlowTypechecking(tree, startSlowTypeCheckingTree, startMillis);

    return result;
  }

  /**
   * Rather than overriding this method, clients should often override {@link
   * #visitAnnotatedType(List,Tree)}. That method also handles the case of annotations at the
   * beginning of a variable or method declaration. javac parses all those annotations as being on
   * the variable or method declaration, even though the ones that are type annotations logically
   * belong to the variable type or method return type.
   */
  @Override
  public Void visitAnnotatedType(AnnotatedTypeTree tree, Void p) {
    visitAnnotatedType(null, tree);
    return super.visitAnnotatedType(tree, p);
  }

  /**
   * Checks an annotated type. Invoked by {@link #visitAnnotatedType(AnnotatedTypeTree, Void)},
   * {@link #visitVariable}, and {@link #visitMethod}. Exists to prevent code duplication among the
   * three. Checking in {@code visitVariable} and {@code visitMethod} is needed because there isn't
   * an AnnotatedTypeTree within a variable declaration or for a method return type -- all the
   * annotations are attached to the VariableTree or MethodTree, respectively.
   *
   * @param annoTrees annotations written before a variable/method declaration, if this type is from
   *     one; null otherwise. This might contain type annotations that the Java parser attached to
   *     the declaration rather than to the type.
   * @param typeTree the type that any type annotations in annoTrees apply to
   */
  public void visitAnnotatedType(
      @Nullable List<? extends AnnotationTree> annoTrees, Tree typeTree) {
    warnAboutIrrelevantJavaTypes(annoTrees, typeTree);
  }

  /**
   * Warns if a type annotation is written on a Java type that is not listed in
   * the @RelevantJavaTypes annotation.
   *
   * @param annoTrees annotations written before a variable/method declaration, if this type is from
   *     one; null otherwise. This might contain type annotations that the Java parser attached to
   *     the declaration rather than to the type.
   * @param typeTree the type that any type annotations in annoTrees apply to
   */
  public void warnAboutIrrelevantJavaTypes(
      @Nullable List<? extends AnnotationTree> annoTrees, Tree typeTree) {
    if (!shouldWarnAboutIrrelevantJavaTypes()) {
      return;
    }

    Tree t = typeTree;
    while (true) {
      switch (t.getKind()) {

        // Recurse for compound types whose top level is not at the far left.
        case ARRAY_TYPE -> {
          t = ((ArrayTypeTree) t).getType();
          continue;
        }
        case MEMBER_SELECT -> {
          t = ((MemberSelectTree) t).getExpression();
          continue;
        }
        case PARAMETERIZED_TYPE -> {
          t = ((ParameterizedTypeTree) t).getType();
          continue;
        }

        // Base cases
        case PRIMITIVE_TYPE, IDENTIFIER -> {
          maybeReportAnnoOnIrrelevant(t, TreeUtils.typeOf(t), annoTrees);
          return;
        }
        case ANNOTATED_TYPE -> {
          AnnotatedTypeTree at = (AnnotatedTypeTree) t;
          ExpressionTree underlying = at.getUnderlyingType();
          maybeReportAnnoOnIrrelevant(t, TreeUtils.typeOf(underlying), at.getAnnotations());
          return;
        }

        default -> {
          return;
        }
      }
    }
  }

  /**
   * If the given Java basetype is not relevant, reports an "anno.on.irrelevant" error if it is
   * annotated. This method does not necessarily issue an error, but it might.
   *
   * @param errorLocation where to report the error
   * @param type the Java basetype
   * @param annos the annotations on the type
   */
  private void maybeReportAnnoOnIrrelevant(
      Tree errorLocation, TypeMirror type, List<? extends AnnotationTree> annos) {
    if (annos.isEmpty()) {
      return;
    }
    List<AnnotationTree> supportedAnnoTrees = supportedAnnoTrees(annos, type);
    if (!supportedAnnoTrees.isEmpty() && !atypeFactory.isRelevant(type)) {
      String extraInfo = atypeFactory.irrelevantExtraMessage();
      checker.reportError(errorLocation, "anno.on.irrelevant", annos, type, extraInfo);
    }
  }

  /**
   * Returns true if the checker should issue warnings about irrelevant Java types.
   *
   * @return true if the checker should issue warnings about irrelevant Java types
   */
  protected boolean shouldWarnAboutIrrelevantJavaTypes() {
    return atypeFactory.relevantJavaTypes != null;
  }

  /**
   * Returns a new list containing only the supported annotations from its argument -- that is,
   * those that are part of the current type system.
   *
   * <p>This method ignores aliases of supported annotations that are declaration annotations,
   * because they might apply to inner types.
   *
   * @param annoTrees annotation trees
   * @param type the type on which {@code annoTrees} were written
   * @return a new list containing only the supported annotations from its argument
   */
  private List<AnnotationTree> supportedAnnoTrees(
      List<? extends AnnotationTree> annoTrees, TypeMirror type) {
    List<AnnotationTree> result = new ArrayList<>(1);
    for (AnnotationTree at : annoTrees) {
      AnnotationMirror anno = TreeUtils.annotationFromAnnotationTree(at);
      if (!AnnotationUtils.isDeclarationAnnotation(anno)
          && atypeFactory.isSupportedQualifier(atypeFactory.canonicalAnnotation(anno, type))) {
        result.add(at);
      }
    }
    return result;
  }

  // **********************************************************************
  // Helper methods to provide a single overriding point
  // **********************************************************************

  /** Cache to avoid calling {@link #getExceptionParameterLowerBoundAnnotations} more than once. */
  private @MonotonicNonNull AnnotationMirrorSet getExceptionParameterLowerBoundAnnotationsCache;

  /**
   * Returns a set of AnnotationMirrors that is a lower bound for exception parameters. The same as
   * {@link #getExceptionParameterLowerBoundAnnotations}, but uses a cache.
   *
   * @return a set of AnnotationMirrors that is a lower bound for exception parameters
   */
  private AnnotationMirrorSet getExceptionParameterLowerBoundAnnotationsCached() {
    if (getExceptionParameterLowerBoundAnnotationsCache == null) {
      getExceptionParameterLowerBoundAnnotationsCache =
          getExceptionParameterLowerBoundAnnotations();
    }
    return getExceptionParameterLowerBoundAnnotationsCache;
  }

  /**
   * Issues an error if the exception parameter is not a supertype of the annotation specified by
   * {@link #getExceptionParameterLowerBoundAnnotations()}, which is top by default.
   *
   * <p>Subclasses can override this method to change the behavior of this check. Subclasses wishing
   * to enforce that exception parameters be annotated with other annotations can just override
   * {@link #getExceptionParameterLowerBoundAnnotations()}.
   *
   * @param tree a CatchTree to check
   */
  protected void checkExceptionParameter(CatchTree tree) {

    AnnotationMirrorSet requiredAnnotations = getExceptionParameterLowerBoundAnnotationsCached();
    VariableTree excParamTree = tree.getParameter();
    AnnotatedTypeMirror excParamType = atypeFactory.getAnnotatedType(excParamTree);

    for (AnnotationMirror required : requiredAnnotations) {
      AnnotationMirror found = excParamType.getPrimaryAnnotationInHierarchy(required);
      assert found != null;
      if (!typeHierarchy.isSubtypeShallowEffective(required, excParamType)) {
        checker.reportError(excParamTree, "exception.parameter", found, required);
      }

      if (excParamType.getKind() == TypeKind.UNION) {
        AnnotatedUnionType aut = (AnnotatedUnionType) excParamType;
        for (AnnotatedTypeMirror alternativeType : aut.getAlternatives()) {
          if (!typeHierarchy.isSubtypeShallowEffective(required, alternativeType)) {
            AnnotationMirror alternativeAnno =
                alternativeType.getPrimaryAnnotationInHierarchy(required);
            checker.reportError(excParamTree, "exception.parameter", alternativeAnno, required);
          }
        }
      }
    }
  }

  /**
   * Returns a set of AnnotationMirrors that is a lower bound for exception parameters. If a user
   * writes a more specific (lower) annotation than this on an exception parameter, the Checker
   * Framework issues a warning indicating that the written annotation cannot be verified.
   *
   * <p>This implementation returns top; subclasses can change this behavior.
   *
   * @return set of annotation mirrors, one per hierarchy, that form a lower bound of annotations
   *     that can be written on an exception parameter
   */
  protected AnnotationMirrorSet getExceptionParameterLowerBoundAnnotations() {
    return qualHierarchy.getTopAnnotations();
  }

  /**
   * Checks the type of the thrown expression.
   *
   * <p>By default, this method checks that the thrown expression is a subtype of top.
   *
   * <p>Issues an error if the thrown expression is not a subtype of the annotation given by {@link
   * #getThrowUpperBoundAnnotations()}, the same as {@link
   * #getExceptionParameterLowerBoundAnnotations()} by default.
   *
   * <p>Subclasses can override this method to change the behavior of this check. Subclasses wishing
   * to enforce that the thrown expression be a subtype of a type besides {@link
   * #getExceptionParameterLowerBoundAnnotations} should override {@link
   * #getThrowUpperBoundAnnotations()}.
   *
   * @param tree a ThrowTree to check
   */
  protected void checkThrownExpression(ThrowTree tree) {
    AnnotatedTypeMirror throwType = atypeFactory.getAnnotatedType(tree.getExpression());
    TypeMirror throwTM = throwType.getUnderlyingType();
    Set<? extends AnnotationMirror> required = getThrowUpperBoundAnnotations();
    switch (throwType.getKind()) {
      case NULL, DECLARED, TYPEVAR, WILDCARD, INTERSECTION -> {
        if (!typeHierarchy.isSubtypeShallowEffective(throwType, required)) {
          AnnotationMirrorSet found = throwType.getAnnotations();
          checker.reportError(tree.getExpression(), "throw", found, required);
        }
      }
      case UNION -> {
        AnnotatedUnionType unionType = (AnnotatedUnionType) throwType;
        AnnotationMirrorSet foundPrimary = unionType.getPrimaryAnnotations();
        if (!qualHierarchy.isSubtypeShallow(foundPrimary, required, throwTM)) {
          checker.reportError(tree.getExpression(), "throw", foundPrimary, required);
        }
        for (AnnotatedTypeMirror altern : unionType.getAlternatives()) {
          TypeMirror alternTM = altern.getUnderlyingType();
          if (!qualHierarchy.isSubtypeShallow(altern.getPrimaryAnnotations(), required, alternTM)) {
            checker.reportError(
                tree.getExpression(), "throw", altern.getPrimaryAnnotations(), required);
          }
        }
      }
      default -> throw new BugInCF("Unexpected throw expression type: " + throwType.getKind());
    }
  }

  /**
   * Returns a set of AnnotationMirrors that is an upper bound for thrown exceptions.
   *
   * <p>Note: by default this method returns {@code getExceptionParameterLowerBoundAnnotations()},
   * so that the same bound is enforced.
   *
   * <p>(Default is top.)
   *
   * @return set of annotation mirrors, one per hierarchy, that form an upper bound of thrown
   *     expressions
   */
  protected AnnotationMirrorSet getThrowUpperBoundAnnotations() {
    return getExceptionParameterLowerBoundAnnotations();
  }

  /**
   * Checks the validity of an assignment (or pseudo-assignment) from a value to a variable and
   * emits an error message (through the compiler's messaging interface) if it is not valid.
   *
   * <p>Because this method is not called for all pseudo-assignments, subclasses should only
   * override this method if {@code varTree} is needed. Otherwise, {@link
   * #commonAssignmentCheck(AnnotatedTypeMirror, ExpressionTree, String, Object...)} or {@link
   * #commonAssignmentCheck(AnnotatedTypeMirror, AnnotatedTypeMirror, Tree, String, Object...)}
   * should be overridden instead.
   *
   * @param varTree the AST node for the lvalue (usually a variable)
   * @param valueExpTree the AST node for the rvalue (the new value)
   * @param errorKey the error message key to use if the check fails
   * @param extraArgs arguments to the error message key, before "found" and "expected" types
   * @return true if the check succeeds, false if an error message was issued
   */
  protected boolean commonAssignmentCheck(
      Tree varTree,
      ExpressionTree valueExpTree,
      @CompilerMessageKey String errorKey,
      Object... extraArgs) {
    if (valueExpTree instanceof ConditionalExpressionTree condExprTree) {
      boolean trueResult =
          commonAssignmentCheck(varTree, condExprTree.getTrueExpression(), "assignment");
      boolean falseResult =
          commonAssignmentCheck(varTree, condExprTree.getFalseExpression(), "assignment");
      return trueResult && falseResult;
    }

    AnnotatedTypeMirror varType = atypeFactory.getAnnotatedTypeLhs(varTree);
    assert varType != null : "no variable found for tree: " + varTree;

    if (!validateType(varTree, varType)) {
      if (showchecks) {
        System.out.printf(
            "%s %s (at %s): actual tree = %s %s%n   expected: %s %s%n",
            this.getClass().getSimpleName(),
            "skipping test whether actual is a subtype of expected"
                + " because validateType() returned false",
            fileAndLineNumber(valueExpTree),
            valueExpTree.getKind(),
            valueExpTree,
            varType.getKind(),
            varType.toString());
      }
      return true;
    }

    return commonAssignmentCheck(varType, valueExpTree, errorKey, extraArgs);
  }

  /**
   * Checks the validity of an assignment (or pseudo-assignment) from {@code valueExpTree} to a
   * variable with type {@code varType} and emits an error message (through the compiler's messaging
   * interface) if it is not valid.
   *
   * <p>Because this method is not called for all pseudo-assignments, subclasses should only
   * override this method if the tree of the value expression is required; otherwise, override
   * {@link #commonAssignmentCheck(AnnotatedTypeMirror, AnnotatedTypeMirror, Tree, String,
   * Object...)}.
   *
   * <p>Overrides to this method should first call {@link #shouldSkipUses(ExpressionTree)} and
   * return if that method returns true.
   *
   * @param varType the annotated type for the lvalue (usually a variable)
   * @param valueExpTree the AST node for the rvalue (the new value)
   * @param errorKey the error message key to use if the check fails
   * @param extraArgs arguments to the error message key, before "found" and "expected" types
   * @return true if the check succeeds, false if an error message was issued
   */
  protected boolean commonAssignmentCheck(
      AnnotatedTypeMirror varType,
      ExpressionTree valueExpTree,
      @CompilerMessageKey String errorKey,
      Object... extraArgs) {
    if (shouldSkipUses(valueExpTree)) {
      return true;
    }
    ExpressionTree valueWithoutParens = TreeUtils.withoutParens(valueExpTree);
    if (valueWithoutParens instanceof ConditionalExpressionTree condExprTree
        && TreeUtils.isPolyExpression(condExprTree)) {
      // A poly conditional expression is compatible with a target type if each of its second and
      // third operands is.  Do not compare the type of the conditional expression with `varType`:
      // the type of an operand that is a lambda or method reference has only default qualifiers.
      // Pass a copy of `varType` because an overriding method can side-effect it, as when the
      // Nullness Checker replaces `@PolyNull` based on the operand.
      boolean trueResult =
          commonAssignmentCheck(
              varType.deepCopy(), condExprTree.getTrueExpression(), errorKey, extraArgs);
      boolean falseResult =
          commonAssignmentCheck(
              varType.deepCopy(), condExprTree.getFalseExpression(), errorKey, extraArgs);
      return trueResult && falseResult;
    }
    if (valueWithoutParens instanceof MemberReferenceTree
        || valueWithoutParens instanceof LambdaExpressionTree) {
      // Member references and lambda expressions are type checked separately
      // and do not need to be checked again as arguments.
      if (showchecks) {
        System.out.printf(
            "%s %s (at %s): actual tree = %s %s%n   expected: %s %s%n",
            this.getClass().getSimpleName(),
            "skipping test whether actual is a subtype of expected"
                + " because member reference and lambda expression are type-checked separately",
            fileAndLineNumber(valueExpTree),
            valueExpTree.getKind(),
            valueExpTree,
            varType.getKind(),
            varType.toString());
      }
      return true;
    }
    boolean result = true;
    if (varType.getKind() == TypeKind.ARRAY
        && valueExpTree instanceof NewArrayTree arrayTree
        && arrayTree.getType() == null) {
      AnnotatedTypeMirror compType = ((AnnotatedArrayType) varType).getComponentType();
      assert arrayTree.getInitializers() != null
          : "array initializers are not expected to be null in: " + valueExpTree;
      result = checkArrayInitialization(compType, arrayTree.getInitializers()) && result;
    }
    if (!validateTypeOf(valueExpTree)) {
      if (showchecks) {
        System.out.printf(
            "%s %s (at %s): actual tree = %s %s%n   expected: %s %s%n",
            this.getClass().getSimpleName(),
            "skipping test whether actual is a subtype of expected"
                + " because validateTypeOf() returned false",
            fileAndLineNumber(valueExpTree),
            valueExpTree.getKind(),
            valueExpTree,
            varType.getKind(),
            varType.toString());
      }
      return result;
    }
    AnnotatedTypeMirror valueType = atypeFactory.getAnnotatedType(valueExpTree);
    if (AnnotatedTypeFactory.debugGat) {
      atypeFactory.logGat(
          "BTV: %s.getAnnotatedType(%s) => %s%n",
          atypeFactory.getClass().getSimpleName(), valueExpTree, valueType);
    }
    assert valueType != null : "null type for expression: " + valueExpTree;
    result = commonAssignmentCheck(varType, valueType, valueExpTree, errorKey, extraArgs) && result;
    return result;
  }

  /**
   * Checks the validity of an assignment (or pseudo-assignment) from {@code valueType} to {@code
   * varType} and emits an error message (through the compiler's messaging interface) if it is not
   * valid.
   *
   * <p>Subclasses should override this method unless the tree for the {@code varType} or {@code
   * valueType} is needed.
   *
   * @param varType the annotated type of the variable
   * @param valueType the annotated type of the value
   * @param errorLocation the location to use when reporting the error message; this is NOT the tree
   *     for {@code valueType} in all cases. If it is a {@code BindingPatternTree}, the assignment
   *     initializes the binding variable, so this method does not issue a {@code monotonic} error.
   * @param errorKey the error message key to use if the check fails
   * @param extraArgs arguments to the error message key, before "found" and "expected" types
   * @return true if the check succeeds, false if an error message was issued
   */
  protected boolean commonAssignmentCheck(
      AnnotatedTypeMirror varType,
      AnnotatedTypeMirror valueType,
      Tree errorLocation,
      @CompilerMessageKey String errorKey,
      Object... extraArgs) {

    commonAssignmentCheckStartDiagnostic(varType, valueType, errorLocation);

    AnnotatedTypeMirror widenedValueType = atypeFactory.getWidenedType(valueType, varType);
    boolean result = typeHierarchy.isSubtype(widenedValueType, varType);

    // TODO: integrate with subtype test.
    if (result) {
      // A binding variable has no earlier value, so its initialization cannot violate monotonicity.
      boolean isBindingInitialization = errorLocation instanceof BindingPatternTree;
      for (Class<? extends Annotation> mono : atypeFactory.getSupportedMonotonicTypeQualifiers()) {
        if (!isBindingInitialization
            && valueType.hasPrimaryAnnotation(mono)
            && varType.hasPrimaryAnnotation(mono)) {
          checker.reportError(
              errorLocation,
              "monotonic",
              mono.getSimpleName(),
              mono.getSimpleName(),
              valueType.toString());
          result = false;
        }
      }
    } else {
      // `result` is false.
      // Use an error key only if it's overridden by a checker.
      // The "found" type is the type that the subtype test compared:  the type of the value after
      // the assignment widens, narrows, unboxes, or boxes it.
      AnnotatedTypeMirror foundType =
          widenedValueType instanceof AnnotatedPrimitiveType primitiveValueType
                  && !varType.getKind().isPrimitive()
              ? atypeFactory.getBoxedType(primitiveValueType, varType.getUnderlyingType())
              : widenedValueType;
      FoundRequired pair = FoundRequired.of(foundType, varType);
      String valueTypeString = pair.found;
      String varTypeString = pair.required;
      checker.reportError(
          errorLocation, errorKey, ArraysP.concatenate(extraArgs, valueTypeString, varTypeString));
    }

    commonAssignmentCheckEndDiagnostic(result, null, varType, valueType, errorLocation);

    return result;
  }

  /**
   * Prints a diagnostic about entering {@code commonAssignmentCheck()}, if the showchecks option
   * was set.
   *
   * @param varType the annotated type of the variable
   * @param valueType the annotated type of the value
   * @param valueExpTree the location to use when reporting the error message
   */
  protected final void commonAssignmentCheckStartDiagnostic(
      AnnotatedTypeMirror varType, AnnotatedTypeMirror valueType, Tree valueExpTree) {
    if (showchecks) {
      System.out.printf(
          "%s %s (at %s): actual tree = %s %s%n     actual: %s %s%n   expected: %s %s%n",
          this.getClass().getSimpleName(),
          "about to test whether actual is a subtype of expected",
          fileAndLineNumber(valueExpTree),
          valueExpTree.getKind(),
          valueExpTree,
          valueType.getKind(),
          valueType.toString(),
          varType.getKind(),
          varType.toString());
    }
  }

  /**
   * Prints a diagnostic about exiting {@code commonAssignmentCheck()}, if the showchecks option was
   * set.
   *
   * @param success true if the check succeeded
   * @param extraMessage information about why the result is what it is; can be null
   * @param varType the annotated type of the variable
   * @param valueType the annotated type of the value
   * @param valueExpTree the location to use when reporting the error message
   */
  protected final void commonAssignmentCheckEndDiagnostic(
      boolean success,
      @Nullable String extraMessage,
      AnnotatedTypeMirror varType,
      AnnotatedTypeMirror valueType,
      Tree valueExpTree) {
    if (showchecks) {
      commonAssignmentCheckEndDiagnostic(
          (success
                  ? "success: actual is subtype of expected"
                  : "FAILURE: actual is not subtype of expected")
              + (extraMessage == null ? "" : " because " + extraMessage),
          varType,
          valueType,
          valueExpTree);
    }
  }

  /**
   * Helper method for printing a diagnostic about exiting {@code commonAssignmentCheck()}, if the
   * showchecks option was set.
   *
   * <p>Most clients should call {@link #commonAssignmentCheckEndDiagnostic(boolean, String,
   * AnnotatedTypeMirror, AnnotatedTypeMirror, Tree)}. The purpose of this method is to permit
   * customizing the message that is printed.
   *
   * @param message the result, plus information about why the result is what it is
   * @param varType the annotated type of the variable
   * @param valueType the annotated type of the value
   * @param valueExpTree the location to use when reporting the error message
   */
  protected final void commonAssignmentCheckEndDiagnostic(
      String message,
      AnnotatedTypeMirror varType,
      AnnotatedTypeMirror valueType,
      Tree valueExpTree) {
    if (showchecks) {
      System.out.printf(
          " %s  (at %s): actual tree = %s %s%n     actual: %s %s%n   expected: %s %s%n",
          message,
          fileAndLineNumber(valueExpTree),
          valueExpTree.getKind(),
          valueExpTree,
          valueType.getKind(),
          valueType.toString(),
          varType.getKind(),
          varType.toString());
    }
  }

  /**
   * Returns "filename:linenumber:columnnumber" for the given tree. For brevity, the filename is
   * given as a simple name, without any directory components. If the line and column numbers are
   * unknown, they are omitted.
   *
   * @param tree a tree
   * @return the location of the given tree in source code
   */
  String fileAndLineNumber(Tree tree) {
    StringBuilder result = new StringBuilder();
    String sourceFileName = root.getSourceFile().getName();
    // The name is a display name, not necessarily a valid host path, so do not use Paths.get().
    int lastSeparator = Math.max(sourceFileName.lastIndexOf('/'), sourceFileName.lastIndexOf('\\'));
    String simpleFileName = sourceFileName.substring(lastSeparator + 1);
    result.append(simpleFileName.isEmpty() ? sourceFileName : simpleFileName);
    @SuppressWarnings("removal") // getStartPosition(Tree) requires JDK 27
    long valuePos = positions.getStartPosition(root, tree);
    LineMap lineMap = root.getLineMap();
    if (valuePos != -1 && lineMap != null) {
      result.append(':');
      result.append(lineMap.getLineNumber(valuePos));
      result.append(':');
      result.append(lineMap.getColumnNumber(valuePos));
    }
    return result.toString();
  }

  /**
   * Class that creates string representations of {@link AnnotatedTypeMirror}s which are only
   * verbose if required to differentiate the two types.
   *
   * <p>It is protected so that a subclass that reports one of the message keys that take a
   * found/required pair, such as {@code override.receiver}, renders the pair the same way that this
   * class does.
   */
  protected static final class FoundRequired {
    /** The found type. */
    public final String found;

    /** The required type. */
    public final String required;

    /**
     * Creates a FoundRequired for two types.
     *
     * @param found the found type
     * @param required the required type
     */
    private FoundRequired(AnnotatedTypeMirror found, AnnotatedTypeMirror required) {
      if (shouldPrintVerbose(found, required)) {
        this.found = found.toString(true);
        this.required = required.toString(true);
      } else {
        this.found = found.toString();
        this.required = required.toString();
      }
    }

    /**
     * Creates a FoundRequired for a type and bounds.
     *
     * @param found the found type
     * @param required the required bounds
     */
    private FoundRequired(AnnotatedTypeMirror found, AnnotatedTypeParameterBounds required) {
      if (shouldPrintVerbose(found, required)) {
        this.found = found.toString(true);
        this.required = required.toString(true);
      } else {
        this.found = found.toString();
        this.required = required.toString();
      }
    }

    /**
     * Creates string representations of {@link AnnotatedTypeMirror}s which are only verbose if
     * required to differentiate the two types.
     *
     * @param found the found type
     * @param required the required type
     * @return a FoundRequired for the two types
     */
    public static FoundRequired of(AnnotatedTypeMirror found, AnnotatedTypeMirror required) {
      return new FoundRequired(found, required);
    }

    /**
     * Creates string representations of {@link AnnotatedTypeMirror} and {@link
     * AnnotatedTypeParameterBounds}s which are only verbose if required to differentiate the two
     * types.
     *
     * @param found the found type
     * @param required the required bounds
     * @return a FoundRequired for the type and the bounds
     */
    public static FoundRequired of(
        AnnotatedTypeMirror found, AnnotatedTypeParameterBounds required) {
      return new FoundRequired(found, required);
    }
  }

  /**
   * Returns true if the verbose toString should be used when printing the two annotated types.
   *
   * @param atm1 the first AnnotatedTypeMirror
   * @param atm2 the second AnnotatedTypeMirror
   * @return true iff neither argument contains "@", or there are two annotated types (in either
   *     ATM) such that their toStrings are the same but their verbose toStrings differ
   */
  private static boolean shouldPrintVerbose(AnnotatedTypeMirror atm1, AnnotatedTypeMirror atm2) {
    if (!atm1.toString().contains("@") && !atm2.toString().contains("@")) {
      return true;
    }
    return containsSameToString(atm1, atm2);
  }

  /**
   * Returns true if the verbose toString should be used when printing the annotated type and the
   * bounds it is not within.
   *
   * @param atm the type
   * @param bounds the bounds
   * @return true iff bounds does not contain "@", or there are two annotated types (in either
   *     argument) such that their toStrings are the same but their verbose toStrings differ
   */
  private static boolean shouldPrintVerbose(
      AnnotatedTypeMirror atm, AnnotatedTypeParameterBounds bounds) {
    if (!atm.toString().contains("@") && !bounds.toString().contains("@")) {
      return true;
    }
    return containsSameToString(atm, bounds.getUpperBound(), bounds.getLowerBound());
  }

  /**
   * A scanner that indicates whether any (component) types have the same toString but different
   * verbose toString. If so, the Checker Framework prints types verbosely.
   */
  private static final SimpleAnnotatedTypeScanner<Boolean, Map<String, String>>
      checkContainsSameToString =
          new SimpleAnnotatedTypeScanner<>(
              (AnnotatedTypeMirror type, Map<String, String> map) -> {
                if (type == null) {
                  return false;
                }
                String simple = type.toString();
                String verbose = map.get(simple);
                if (verbose == null) {
                  map.put(simple, type.toString(true));
                  return false;
                } else {
                  return !verbose.equals(type.toString(true));
                }
              },
              Boolean::logicalOr,
              false);

  /**
   * Returns true iff there are two annotated types (anywhere in any ATM) such that their toStrings
   * are the same but their verbose toStrings differ. If so, the Checker Framework prints types
   * verbosely.
   *
   * @param atms annotated type mirrors to compare
   * @return true iff there are two annotated types (anywhere in any ATM) such that their toStrings
   *     are the same but their verbose toStrings differ
   */
  private static boolean containsSameToString(AnnotatedTypeMirror... atms) {
    Map<String, String> simpleToVerbose = new HashMap<>();
    for (AnnotatedTypeMirror atm : atms) {
      if (checkContainsSameToString.visit(atm, simpleToVerbose)) {
        return true;
      }
    }

    return false;
  }

  /**
   * Checks that the array initializers are consistent with the array type.
   *
   * @param type the array element type
   * @param initializers the initializers
   * @return true if the check succeeds, false if an error message was issued
   */
  protected boolean checkArrayInitialization(
      AnnotatedTypeMirror type, List<? extends ExpressionTree> initializers) {
    // TODO: set assignment context like for method arguments?
    // Also in AbstractFlow.
    boolean result = true;
    for (ExpressionTree init : initializers) {
      result = commonAssignmentCheck(type, init, "array.initializer") && result;
    }
    return result;
  }

  /**
   * Checks that the annotations on the type arguments supplied to a type or a method invocation are
   * within the bounds of the type variables as declared, and issues the "type.argument" error if
   * they are not.
   *
   * @param toptree the tree for error reporting, only used for inferred type arguments
   * @param paramBounds the bounds of the type parameters from a class or method declaration
   * @param typeargs the type arguments from the type or method invocation
   * @param typeargTrees the type arguments as trees, used for error reporting
   */
  protected void checkTypeArguments(
      Tree toptree,
      List<? extends AnnotatedTypeParameterBounds> paramBounds,
      List<? extends AnnotatedTypeMirror> typeargs,
      List<? extends Tree> typeargTrees,
      CharSequence typeOrMethodName,
      List<?> paramNames) {

    // System.out.printf("BaseTypeVisitor.checkTypeArguments: %s, TVs: %s, TAs: %s, TATs: %s%n",
    //         toptree, paramBounds, typeargs, typeargTrees);

    // If there are no type variables, do nothing.
    if (paramBounds.isEmpty()) {
      return;
    }

    int size = paramBounds.size();
    assert size == typeargs.size()
        : "BaseTypeVisitor.checkTypeArguments: mismatch between type arguments: "
            + typeargs
            + " and type parameter bounds"
            + paramBounds;

    for (int i = 0; i < size; i++) {

      AnnotatedTypeParameterBounds bounds = paramBounds.get(i);
      AnnotatedTypeMirror typeArg = typeargs.get(i);

      if (atypeFactory.ignoreRawTypeArguments
          && AnnotatedTypes.isTypeArgOfRawType(bounds.getUpperBound())) {
        continue;
      }

      AnnotatedTypeMirror paramUpperBound = bounds.getUpperBound();

      Tree reportErrorToTree;
      if (typeargTrees == null || typeargTrees.isEmpty()) {
        // The type arguments were inferred, report the error on the method invocation.
        reportErrorToTree = toptree;
      } else {
        reportErrorToTree = typeargTrees.get(i);
      }

      checkHasQualifierParameterAsTypeArgument(typeArg, paramUpperBound, toptree);
      commonAssignmentCheck(
          paramUpperBound,
          typeArg,
          reportErrorToTree,
          "type.argument",
          paramNames.get(i),
          typeOrMethodName);

      if (!typeHierarchy.isSubtype(bounds.getLowerBound(), typeArg)) {
        FoundRequired fr = FoundRequired.of(typeArg, bounds);
        checker.reportError(
            reportErrorToTree,
            "type.argument",
            paramNames.get(i),
            typeOrMethodName,
            fr.found,
            fr.required);
      }
    }
  }

  /**
   * Reports an error if the type argument has a qualifier parameter and the type parameter upper
   * bound does not have a qualifier parameter.
   *
   * @param typeArgument type argument
   * @param typeParameterUpperBound upper bound of the type parameter
   * @param reportError where to report the error
   */
  private void checkHasQualifierParameterAsTypeArgument(
      AnnotatedTypeMirror typeArgument,
      AnnotatedTypeMirror typeParameterUpperBound,
      Tree reportError) {
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      if (atypeFactory.hasQualifierParameterInHierarchy(typeArgument, top)
          && !getTypeFactory().hasQualifierParameterInHierarchy(typeParameterUpperBound, top)) {
        checker.reportError(reportError, "type.argument.hasqualparam", top);
      }
    }
  }

  /**
   * Returns true if subtype checks on the receiver should be skipped when checking method
   * invocability. A visitor can, for example, allow a method to be invoked even if the receivers
   * are siblings in a hierarchy, provided that some other condition (implemented by the visitor) is
   * satisfied.
   *
   * @param tree the method invocation tree
   * @param methodDefinitionReceiver the ATM of the receiver of the method definition
   * @param methodCallReceiver the ATM of the receiver of the method call
   * @return true if subtype checks on the receiver should be skipped
   */
  protected boolean skipReceiverSubtypeCheck(
      MethodInvocationTree tree,
      AnnotatedTypeMirror methodDefinitionReceiver,
      AnnotatedTypeMirror methodCallReceiver) {
    return false;
  }

  /**
   * Checks whether the method can be invoked using the receiver of the 'tree' method invocation,
   * and issues a "method.invocation" error if the invocation is invalid.
   *
   * <p>This implementation tests whether the receiver in the method invocation is a subtype of the
   * method receiver type. This behavior can be specialized by overriding skipReceiverSubtypeCheck.
   *
   * @param method the type of the invoked method
   * @param tree the method invocation tree
   */
  protected void checkMethodInvocability(
      AnnotatedExecutableType method, MethodInvocationTree tree) {
    if (method.getReceiverType() == null) {
      // Static methods don't have a receiver to check.
      return;
    }
    if (method.getElement().getKind() == ElementKind.CONSTRUCTOR) {
      // TODO: Explicit "this()" calls of constructors have an implicit passed
      // from the enclosing constructor. We must not use the self type, but
      // instead should find a way to determine the receiver of the enclosing constructor.
      // rcv =
      // ((AnnotatedExecutableType)atypeFactory.getAnnotatedType(atypeFactory.getEnclosingMethod(tree))).getReceiverType();
      return;
    }

    AnnotatedTypeMirror erasedMethodReceiver = method.getReceiverType().getErased();
    AnnotatedTypeMirror erasedTreeReceiver = erasedMethodReceiver.shallowCopy(false);
    AnnotatedTypeMirror treeReceiver = atypeFactory.getReceiverType(tree);

    erasedTreeReceiver.addAnnotations(treeReceiver.getAnnotations());

    if (!skipReceiverSubtypeCheck(tree, erasedMethodReceiver, treeReceiver)) {
      // The diagnostic can be a bit misleading because the check is of the receiver but
      // `tree` is the entire method invocation (where the receiver might be implicit).
      commonAssignmentCheckStartDiagnostic(erasedMethodReceiver, erasedTreeReceiver, tree);
      boolean success = typeHierarchy.isSubtype(erasedTreeReceiver, erasedMethodReceiver);
      commonAssignmentCheckEndDiagnostic(
          success, null, erasedMethodReceiver, erasedTreeReceiver, tree);
      if (!success) {
        // Don't report the erased types because they show up with '</*RAW*/>' as type args.
        reportMethodInvocabilityError(tree, treeReceiver, method.getReceiverType());
      }
    }
  }

  /**
   * Reports a method invocability error. Allows checkers to change how the message is output.
   *
   * @param tree the AST node at which to report the error
   * @param found the actual type of the receiver
   * @param expected the expected type of the receiver
   */
  protected void reportMethodInvocabilityError(
      MethodInvocationTree tree, AnnotatedTypeMirror found, AnnotatedTypeMirror expected) {
    checker.reportError(
        tree,
        "method.invocation",
        TreeUtils.elementFromUse(tree),
        found.toString(),
        expected.toString());
  }

  /**
   * Checks that the (explicit) annotations on a new class tree are comparable to the result type of
   * the constructor. Issues an error if not.
   *
   * <p>Issues a warning if the annotations on the constructor invocation are a subtype of the
   * constructor result type. This is equivalent to down-casting.
   */
  protected void checkConstructorInvocation(
      AnnotatedDeclaredType invocation,
      AnnotatedExecutableType constructor,
      NewClassTree newClassTree) {
    // Only check the primary annotations, the type arguments are checked elsewhere.
    AnnotationMirrorSet explicitAnnos = atypeFactory.getExplicitNewClassAnnos(newClassTree);
    if (explicitAnnos.isEmpty()) {
      return;
    }
    AnnotatedTypeMirror retType = constructor.getReturnType();
    for (AnnotationMirror explicit : explicitAnnos) {
      // The return type of the constructor (resultAnnos) must be comparable to the
      // annotations on the constructor invocation (explicitAnnos).
      boolean resultIsSubtypeOfExplicit =
          typeHierarchy.isSubtypeShallowEffective(retType, explicit);
      if (!resultIsSubtypeOfExplicit) {
        if (!typeHierarchy.isSubtypeShallowEffective(explicit, retType)) {
          AnnotationMirror resultAnno = retType.getPrimaryAnnotationInHierarchy(explicit);
          checker.reportError(
              newClassTree, "constructor.invocation", constructor.toString(), explicit, resultAnno);
        } else {
          AnnotationMirror resultAnno = retType.getPrimaryAnnotationInHierarchy(explicit);
          // Issue a warning if the annotations on the constructor invocation is a subtype of
          // the constructor result type. This is equivalent to down-casting.
          checker.reportWarning(
              newClassTree, "cast.unsafe.constructor.invocation", resultAnno, explicit);
        }
      }
    }

    // TODO: what properties should hold for constructor receivers for
    // inner type instantiations?
  }

  /**
   * A helper method to check that each passed argument is a subtype of the corresponding required
   * argument. Issues an "argument" error for each passed argument that is not a subtype of the
   * required one.
   *
   * <p>Note this method requires the lists to have the same length, as it does not handle cases
   * like varargs.
   *
   * @see #checkVarargs(AnnotatedTypeMirror.AnnotatedExecutableType, Tree)
   * @param requiredTypes the required types. This can differ from the formal parameter types,
   *     because it replaces a varargs parameter by multiple parameters with the vararg's element
   *     type.
   * @param passedArgs the expressions passed to the corresponding types
   * @param executableName the name of the method or constructor being called
   * @param paramNames the names of the callee's formal parameters
   */
  protected void checkArguments(
      List<? extends AnnotatedTypeMirror> requiredTypes,
      List<? extends ExpressionTree> passedArgs,
      CharSequence executableName,
      List<?> paramNames) {
    int numRequired = requiredTypes.size();
    assert numRequired == passedArgs.size()
        : String.format(
            "numRequired %d should equal %d in checkArguments(%s, %s, %s, %s)",
            numRequired,
            passedArgs.size(),
            listToString(requiredTypes),
            listToString(passedArgs),
            executableName,
            listToString(paramNames));
    int maxParamNamesIndex = paramNames.size() - 1;
    // Rather weak assertion, due to how varargs parameters are treated.
    assert numRequired >= maxParamNamesIndex
        : String.format(
            "mismatched lengths %d %d %d checkArguments(%s, %s, %s, %s)",
            numRequired,
            passedArgs.size(),
            paramNames.size(),
            listToString(requiredTypes),
            listToString(passedArgs),
            executableName,
            listToString(paramNames));

    for (int i = 0; i < numRequired; ++i) {
      AnnotatedTypeMirror requiredType = requiredTypes.get(i);
      ExpressionTree passedArg = passedArgs.get(i);
      Object paramName = paramNames.get(Math.min(i, maxParamNamesIndex));
      commonAssignmentCheck(
          requiredType,
          passedArg,
          "argument",
          // TODO: for expanded varargs parameters, maybe adjust the name
          paramName,
          executableName);
      scan(passedArg, null);
    }
  }

  // com.sun.tools.javac.util.List has a toString that does not include surrounding "[...]",
  // making it hard to interpret in messages.
  /**
   * Produces a printed representation of a list, in the standard format with surrounding "[...]".
   *
   * @param lst a list to format
   * @return the printed representation of the list
   */
  private String listToString(List<?> lst) {
    StringJoiner result = new StringJoiner(",", "[", "]");
    for (Object elt : lst) {
      result.add(elt.toString());
    }
    return result.toString();
  }

  /**
   * Returns true if both types are type variables and outer contains inner. Outer contains inner
   * implies: {@literal inner.upperBound <: outer.upperBound outer.lowerBound <: inner.lowerBound}.
   *
   * @param inner the type that might be contained
   * @param outer the type that might contain {@code inner}
   * @return true if both types are type variables and outer contains inner
   * @deprecated The override checks no longer use containment. They express the overriding method's
   *     signature in terms of the overridden method's type variables, and they compare the type
   *     variables' bounds separately; see {@link OverrideChecker#checkTypeParameterBounds}.
   */
  @Deprecated(forRemoval = true, since = "4.4.0") // 2026-09-18
  @SuppressWarnings("removal") // calls areCorrespondingTypeVariables, also deprecated for removal
  protected boolean testTypevarContainment(AnnotatedTypeMirror inner, AnnotatedTypeMirror outer) {
    if (inner.getKind() == TypeKind.TYPEVAR && outer.getKind() == TypeKind.TYPEVAR) {

      AnnotatedTypeVariable innerAtv = (AnnotatedTypeVariable) inner;
      AnnotatedTypeVariable outerAtv = (AnnotatedTypeVariable) outer;

      if (AnnotatedTypes.areCorrespondingTypeVariables(elements, innerAtv, outerAtv)) {
        return typeHierarchy.isSubtype(innerAtv.getUpperBound(), outerAtv.getUpperBound())
            && typeHierarchy.isSubtype(outerAtv.getLowerBound(), innerAtv.getLowerBound());
      }
    }

    return false;
  }

  /**
   * Creates an OverrideChecker.
   *
   * <p>This exists so that subclasses can subclass OverrideChecker and use their subclass instead
   * of using OverrideChecker itself.
   *
   * @param overriderTree the AST node of the overriding method or method reference
   * @param overriderMethodType the type of the overriding method
   * @param overriderType the type enclosing the overrider method, usually an AnnotatedDeclaredType;
   *     for method references, it might be something else
   * @param overriderReturnType the return type of the overriding method
   * @param overriddenMethodType the type of the overridden method
   * @param overriddenType the declared type enclosing the overridden method
   * @param overriddenReturnType the return type of the overridden method
   * @return an OverrideChecker
   */
  protected OverrideChecker createOverrideChecker(
      Tree overriderTree,
      AnnotatedExecutableType overriderMethodType,
      AnnotatedTypeMirror overriderType,
      AnnotatedTypeMirror overriderReturnType,
      AnnotatedExecutableType overriddenMethodType,
      AnnotatedDeclaredType overriddenType,
      AnnotatedTypeMirror overriddenReturnType) {
    return new OverrideChecker(
        this,
        overriderTree,
        overriderMethodType,
        overriderType,
        overriderReturnType,
        overriddenMethodType,
        overriddenType,
        overriddenReturnType);
  }

  /**
   * Type-checks that a method can override another method. Uses an OverrideChecker subclass as
   * created by {@link #createOverrideChecker}. This version of the method uses the annotated type
   * factory to get the annotated type of the overriding method, and does NOT expose that type.
   *
   * @see #checkOverride(MethodTree, AnnotatedTypeMirror.AnnotatedExecutableType,
   *     AnnotatedTypeMirror.AnnotatedDeclaredType, AnnotatedTypeMirror.AnnotatedExecutableType,
   *     AnnotatedTypeMirror.AnnotatedDeclaredType)
   * @param overriderTree declaration tree of overriding method
   * @param overriderType type of overriding class
   * @param overriddenMethodType type of overridden method
   * @param overriddenType type of overridden class
   * @return true if the override is allowed
   */
  protected boolean checkOverride(
      MethodTree overriderTree,
      AnnotatedDeclaredType overriderType,
      AnnotatedExecutableType overriddenMethodType,
      AnnotatedDeclaredType overriddenType) {

    // Get the type of the overriding method.
    AnnotatedExecutableType overriderMethodType = atypeFactory.getAnnotatedType(overriderTree);

    // Call the other version of the method, which takes overriderMethodType. Both versions
    // exist to allow checkers to override one or the other depending on their needs.
    return checkOverride(
        overriderTree, overriderMethodType, overriderType, overriddenMethodType, overriddenType);
  }

  /**
   * Type-checks that a method can override another method. Uses an OverrideChecker subclass as
   * created by {@link #createOverrideChecker}. This version of the method exposes the
   * AnnotatedExecutableType of the overriding method. Override this version of the method if you
   * need to access that type.
   *
   * @see #checkOverride(MethodTree, AnnotatedTypeMirror.AnnotatedDeclaredType,
   *     AnnotatedTypeMirror.AnnotatedExecutableType, AnnotatedTypeMirror.AnnotatedDeclaredType)
   * @param overriderTree declaration tree of overriding method
   * @param overriderMethodType type of the overriding method
   * @param overriderType type of overriding class
   * @param overriddenMethodType type of overridden method
   * @param overriddenType type of overridden class
   * @return true if the override is allowed
   */
  protected boolean checkOverride(
      MethodTree overriderTree,
      AnnotatedExecutableType overriderMethodType,
      AnnotatedDeclaredType overriderType,
      AnnotatedExecutableType overriddenMethodType,
      AnnotatedDeclaredType overriddenType) {

    // This needs to be done before overriderMethodType.getReturnType() and
    // overriddenMethodType.getReturnType()
    if (overriderMethodType.getTypeVariables().isEmpty()
        && !overriddenMethodType.getTypeVariables().isEmpty()) {
      overriddenMethodType = overriddenMethodType.getErased();
    }

    OverrideChecker overrideChecker =
        createOverrideChecker(
            overriderTree,
            overriderMethodType,
            overriderType,
            overriderMethodType.getReturnType(),
            overriddenMethodType,
            overriddenType,
            overriddenMethodType.getReturnType());

    return overrideChecker.checkOverride();
  }

  /**
   * Checks that a method reference is allowed. Uses the OverrideChecker class.
   *
   * @param memberReferenceTree the tree for the method reference
   * @return true if the method reference is allowed
   */
  protected boolean checkMethodReferenceAsOverride(
      MemberReferenceTree memberReferenceTree, Void p) {

    FnInterfaceAndType result = atypeFactory.getFnInterfaceFromTree(memberReferenceTree);
    // The type to which the member reference is assigned -- also known as the target type of
    // the reference.
    AnnotatedTypeMirror functionalInterface = result.functionalInterfaceType();
    // The type of the single method that is declared by the functional interface.
    AnnotatedExecutableType functionType = result.functionType();

    // ========= Overriding Type =========
    // This doesn't get the correct type for a "MyOuter.super" based on the receiver of the
    // enclosing method.
    // That is handled separately in method receiver check.

    // The tree before :: is an expression or type use.
    ExpressionTree preColonTree = memberReferenceTree.getQualifierExpression();
    MemberReferenceKind memRefKind =
        MemberReferenceKind.getMemberReferenceKind(memberReferenceTree);
    AnnotatedTypeMirror enclosingType;
    if (TreeUtils.isRawTypedMemberReference(memberReferenceTree)) {
      TypeElement typeElt = TypesUtils.getTypeElement(TreeUtils.typeOf(preColonTree));
      enclosingType = atypeFactory.getAnnotatedType(typeElt);
    } else if (memberReferenceTree.getMode() == ReferenceMode.NEW
        || memRefKind == MemberReferenceKind.UNBOUND
        || memRefKind == MemberReferenceKind.STATIC) {
      // The tree before :: is a type tree.
      enclosingType = atypeFactory.getAnnotatedTypeFromTypeTree(preColonTree);
    } else {
      // The tree before :: is an expression.
      enclosingType = atypeFactory.getAnnotatedType(preColonTree);
    }

    // ========= Overriding Executable =========
    // The ::method element, see JLS 15.13.1 Compile-Time Declaration of a Method Reference
    ExecutableElement compileTimeDeclaration = TreeUtils.elementFromUse(memberReferenceTree);

    ParameterizedExecutableType preInference =
        atypeFactory.methodFromUseWithoutTypeArgInference(
            memberReferenceTree, compileTimeDeclaration, enclosingType);
    if (TreeUtils.needsTypeArgInference(memberReferenceTree)) {
      if (!checkTypeArgumentInference(memberReferenceTree, preInference.executableType())) {
        return true;
      }
    }

    // The type of the compileTimeDeclaration if it were invoked with a receiver expression
    // of type {@code type}
    var parameterizedInvocationType =
        atypeFactory.methodFromUse(memberReferenceTree, compileTimeDeclaration, enclosingType);
    AnnotatedExecutableType invocationType = parameterizedInvocationType.executableType();

    // The type arguments of the compile-time declaration must be within its type parameters'
    // bounds.  OverrideChecker cannot compare the two methods' type parameter bounds, because the
    // type parameters of the compile-time declaration do not correspond to those of the function
    // type.
    if (!shouldSkipUses(memberReferenceTree)) {
      checkTypeArguments(
          memberReferenceTree,
          CollectionsP.mapList(AnnotatedTypeVariable::getBounds, invocationType.getTypeVariables()),
          parameterizedInvocationType.typeArgs(),
          memberReferenceTree.getTypeArguments(),
          ElementUtils.getSimpleDescription(compileTimeDeclaration),
          compileTimeDeclaration.getTypeParameters());
    }

    // This needs to be done before invocationType.getReturnType() and
    // functionType.getReturnType()
    if (invocationType.getTypeVariables().isEmpty() && !functionType.getTypeVariables().isEmpty()) {
      functionType = functionType.getErased();
    }

    // Use the function type's parameters to resolve polymorphic qualifiers.
    QualifierPolymorphism poly = atypeFactory.getQualifierPolymorphism();
    poly.resolve(memberReferenceTree, functionType, invocationType);

    AnnotatedTypeMirror invocationReturnType;
    if (compileTimeDeclaration.getKind() == ElementKind.CONSTRUCTOR) {
      if (enclosingType.getKind() == TypeKind.ARRAY) {
        // Special casing for the return of array constructor
        invocationReturnType = enclosingType;
      } else {
        invocationReturnType =
            atypeFactory.getResultingTypeOfConstructorMemberReference(
                memberReferenceTree, invocationType);
      }
    } else {
      invocationReturnType = invocationType.getReturnType();
    }

    AnnotatedTypeMirror functionTypeReturnType = functionType.getReturnType();
    if (functionTypeReturnType.getKind() == TypeKind.VOID) {
      // If the functional interface return type is void, the overriding return type doesn't
      // matter.
      functionTypeReturnType = invocationReturnType;
    }

    if (functionalInterface.getKind() == TypeKind.DECLARED) {
      // Check the member reference as if invocationType overrides functionType.
      OverrideChecker overrideChecker =
          createOverrideChecker(
              memberReferenceTree,
              invocationType,
              enclosingType,
              invocationReturnType,
              functionType,
              (AnnotatedDeclaredType) functionalInterface,
              functionTypeReturnType);
      return overrideChecker.checkOverride();
    } else {
      // If the functionalInterface is not a declared type, it must be from a wildcard from a
      // raw type. In that case, only return false if raw types should not be ignored.
      return !atypeFactory.ignoreRawTypeArguments;
    }
  }

  /**
   * Call this only when the current path is an identifier.
   *
   * @return the enclosing member select, or null if the identifier is not the field in a member
   *     selection
   */
  protected @Nullable MemberSelectTree enclosingMemberSelect() {
    TreePath path = this.getCurrentPath();
    assert path.getLeaf() instanceof IdentifierTree
        : "expected identifier, found: " + path.getLeaf();
    if (path.getParentPath().getLeaf() instanceof MemberSelectTree) {
      return (MemberSelectTree) path.getParentPath().getLeaf();
    } else {
      return null;
    }
  }

  /**
   * Returns the statement that encloses the given one.
   *
   * @param tree an AST node that is on the current path
   * @return the statement that encloses the given one
   */
  protected @Nullable Tree enclosingStatement(@FindDistinct Tree tree) {
    TreePath path = this.getCurrentPath();
    while (path != null && path.getLeaf() != tree) {
      path = path.getParentPath();
    }

    if (path != null) {
      return path.getParentPath().getLeaf();
    } else {
      return null;
    }
  }

  @Override
  public Void visitIdentifier(IdentifierTree tree, Void p) {
    checkAccess(tree, p);
    return super.visitIdentifier(tree, p);
  }

  /**
   * Issues an error if access is not allowed, based on an {@code @Unused} annotation.
   *
   * @param identifierTree the identifier being accessed; the method does nothing if it is not a
   *     field
   * @param p ignored
   */
  protected void checkAccess(IdentifierTree identifierTree, Void p) {
    MemberSelectTree memberSel = enclosingMemberSelect();
    ExpressionTree tree;
    Element elem;

    if (memberSel == null) {
      tree = identifierTree;
      elem = TreeUtils.elementFromUse(identifierTree);
    } else {
      tree = memberSel;
      elem = TreeUtils.elementFromUse(memberSel);
    }

    if (elem == null || !elem.getKind().isField()) {
      return;
    }

    AnnotatedTypeMirror receiver = atypeFactory.getReceiverType(tree);

    checkAccessAllowed(elem, receiver, tree);
  }

  /**
   * Issues an error if access is not allowed, based on an @Unused annotation.
   *
   * @param field the field to be accessed, whose declaration might be annotated by @Unused. It can
   *     also be (for example) {@code this}, in which case {@code receiverType} is null.
   * @param receiverType the type of the expression whose field is accessed; null if the field is
   *     static
   * @param accessTree the access expression
   */
  protected void checkAccessAllowed(
      Element field,
      @Nullable AnnotatedTypeMirror receiverType,
      @FindDistinct ExpressionTree accessTree) {
    AnnotationMirror unused = atypeFactory.getDeclAnnotation(field, Unused.class);
    if (unused == null) {
      return;
    }

    String when = AnnotationUtils.getElementValueClassName(unused, unusedWhenElement).toString();

    // TODO: Don't just look at the receiver type, but at the declaration annotations on the
    // receiver.  (That will enable handling type annotations that are not part of the type
    // system being checked.)

    // TODO: This requires exactly the same type qualifier, but it should permit subqualifiers.
    if (!AnnotationUtils.containsSameByName(receiverType.getPrimaryAnnotations(), when)) {
      return;
    }

    Tree tree = this.enclosingStatement(accessTree);

    if (tree instanceof AssignmentTree at
        && at.getVariable() == accessTree
        && at.getExpression().getKind() == Tree.Kind.NULL_LITERAL) {
      // Assigning unused to null is OK.
      return;
    }

    checker.reportError(accessTree, "unallowed.access", field, receiverType);
  }

  /**
   * Tests that the qualifiers present on {@code useType} are valid qualifiers, given the qualifiers
   * on the declaration of the type, {@code declarationType}.
   *
   * <p>The check is shallow, as it does not descend into generic or array types (i.e., it performs
   * the validity check only on the raw type or outermost array dimension). {@link
   * BaseTypeVisitor#validateTypeOf(Tree)} would call this for each type argument or array dimension
   * separately.
   *
   * <p>In most cases, {@code useType} simply needs to be a subtype of {@code declarationType}. If a
   * type system makes exceptions to this rule, its implementation should override this method.
   *
   * <p>This method is not called if {@link
   * BaseTypeValidator#shouldCheckTopLevelDeclaredOrPrimitiveType(AnnotatedTypeMirror, Tree)}
   * returns false -- by default, it is not called on the top level for locals and expressions. To
   * enforce a type validity property everywhere, override methods such as {@link
   * BaseTypeValidator#visitDeclared} rather than this method.
   *
   * @param declarationType the type of the class (TypeElement), whose primary qualifiers are the
   *     qualifier upper bounds for a use of the class, as returned by {@link
   *     AnnotatedTypeFactory#getTypeDeclarationBounds}
   * @param useType the use of the class (instance type)
   * @param tree the tree where the type is used
   * @return true if the useType is a valid use of declarationType
   */
  public boolean isValidUse(
      AnnotatedDeclaredType declarationType, AnnotatedDeclaredType useType, Tree tree) {
    // Don't use isSubtype(ATM, ATM) because it will return false if the types have qualifier
    // parameters.
    AnnotationMirrorSet tops = qualHierarchy.getTopAnnotations();
    AnnotationMirrorSet upperBounds = declarationType.getPrimaryAnnotations();
    for (AnnotationMirror top : tops) {
      AnnotationMirror upperBound = qualHierarchy.findAnnotationInHierarchy(upperBounds, top);
      if (!typeHierarchy.isSubtypeShallowEffective(useType, upperBound)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Tests that the qualifiers present on the primitive type are valid.
   *
   * @param type the use of the primitive type
   * @param tree the tree where the type is used
   * @return true if the type is a valid use of the primitive type
   */
  public boolean isValidUse(AnnotatedPrimitiveType type, Tree tree) {
    AnnotationMirrorSet bounds = atypeFactory.getTypeDeclarationBounds(type.getUnderlyingType());
    return typeHierarchy.isSubtypeShallowEffective(type, bounds);
  }

  /**
   * Tests that the qualifiers present on the array type are valid. This method will be invoked for
   * each array level independently, i.e., this method only needs to check the top-level qualifiers
   * of an array.
   *
   * @param type the array type use
   * @param tree the tree where the type is used
   * @return true if the type is a valid array type
   */
  public boolean isValidUse(AnnotatedArrayType type, Tree tree) {
    AnnotationMirrorSet bounds = atypeFactory.getTypeDeclarationBounds(type.getUnderlyingType());
    return typeHierarchy.isSubtypeShallowEffective(type, bounds);
  }

  /**
   * Returns true if the tree expressed by the passed type tree is a valid type, and emits an error
   * if that is not the case (e.g., '@Mutable String'). If the tree is a method or constructor,
   * checks the return type.
   *
   * @param tree the AST type supplied by the user
   * @return true if the tree is a valid type
   */
  public boolean validateTypeOf(Tree tree) {
    if (tree instanceof ParenthesizedTree parenthesizedTree) {
      ExpressionTree withoutParens = TreeUtils.withoutParens(parenthesizedTree);
      if (withoutParens instanceof TypeCastTree
          || withoutParens instanceof NewArrayTree
          || withoutParens instanceof NewClassTree) {
        // Validate the expression itself, as the visitor method for it does, so that the result
        // for it is reused and its errors are reported only once.  For example,
        // commonAssignmentCheck validates the initializer `((@Tainted @Untainted String) o)`.
        return validateTypeOf(withoutParens);
      }
    }
    AnnotatedTypeMirror type;
    // It's quite annoying that there is no TypeTree.
    switch (tree.getKind()) {
      case PRIMITIVE_TYPE,
          PARAMETERIZED_TYPE,
          TYPE_PARAMETER,
          ARRAY_TYPE,
          UNBOUNDED_WILDCARD,
          EXTENDS_WILDCARD,
          SUPER_WILDCARD,
          ANNOTATED_TYPE ->
          type = atypeFactory.getAnnotatedTypeFromTypeTree(tree);
      case METHOD -> {
        type = atypeFactory.getMethodReturnType((MethodTree) tree);
        if (type == null || type.getKind() == TypeKind.VOID) {
          // Nothing to do for void methods.
          // Note that for a constructor the AnnotatedExecutableType does
          // not use void as return type.
          return true;
        }
      }
      case MEMBER_SELECT -> {
        type = atypeFactory.getAnnotatedType(tree);
        if (type instanceof AnnotatedDeclaredType declaredType
            && TreeUtils.elementFromTree(tree) instanceof TypeElement) {
          // `tree` is a type, such as `Outer<@Nullable String>.Inner` in `o instanceof
          // Outer<@Nullable String>.Inner`.  `getAnnotatedType` computes its type from the
          // declaration of `Inner`, so the enclosing type lacks the annotations written in `tree`.
          // If the prefix is neither the enclosing type nor a subtype of it, then
          // TypeFromTypeTreeVisitor does not compute the enclosing type from `tree`, so keep the
          // one that `getAnnotatedType` computes.
          AnnotatedDeclaredType enclosingType = declaredType.getEnclosingType();
          if (enclosingType != null
              && TreeUtils.prefixIsEnclosingTypeOrSubtype(
                  ((MemberSelectTree) tree).getExpression(),
                  enclosingType.getUnderlyingType(),
                  atypeFactory.types)
              && atypeFactory.getAnnotatedTypeFromTypeTree(tree)
                  instanceof AnnotatedDeclaredType typeFromTypeTree) {
            declaredType.setEnclosingType(typeFromTypeTree.getEnclosingType());
          }
        }
      }
      case TYPE_CAST, NEW_ARRAY, NEW_CLASS -> {
        Boolean previousResult = expressionValidity.get(tree);
        if (previousResult != null) {
          // Do not report the errors in the type that the expression writes again.
          return previousResult;
        }
        // The type of a cast expression is the capture of the cast type, whose captured type
        // variables do not correspond to the wildcard trees in the cast type tree.  For a declared
        // cast type, validate the cast type as written, so that BaseTypeValidator validates, for
        // example, the bound `Strict<@Nullable String>` in `(List<? extends Strict<@Nullable
        // String>>) o` with the tree that writes it.  BaseTypeValidator#visitParameterizedType
        // applies capture conversion itself.  For any other cast type, such as an intersection
        // type, getUncapturedCastType returns the captured type.
        type =
            tree instanceof TypeCastTree typeCastTree
                ? getUncapturedCastType(typeCastTree)
                : atypeFactory.getAnnotatedType(tree);
        boolean result = validateType(tree, type);
        expressionValidity.put(tree, result);
        return result;
      }
      default -> type = atypeFactory.getAnnotatedType(tree);
    }
    return validateType(tree, type);
  }

  /**
   * Returns true if the type and corresponding type tree is a valid type, and emits an error if
   * that is not the case (e.g., '@Mutable String'). If the tree is a method or constructor, tests
   * the return type.
   *
   * @param tree the type tree supplied by the user
   * @param type the type corresponding to tree
   * @return true if the type is valid
   */
  protected boolean validateType(Tree tree, AnnotatedTypeMirror type) {
    return typeValidator.isValid(type, tree);
  }

  // This is a test to ensure that all types are valid
  protected final TypeValidator typeValidator;

  protected TypeValidator createTypeValidator() {
    return new BaseTypeValidator(checker, this, atypeFactory);
  }

  // **********************************************************************
  // Random helper methods
  // **********************************************************************

  /**
   * Returns true if the expression should not be checked because of the tree referring to
   * unannotated classes, as specified in the {@code checker.skipUses} property.
   *
   * <p>It returns true if exprTree is a method invocation or a field access to a class whose
   * qualified name matches the {@code checker.skipUses} property.
   *
   * @param exprTree any expression tree
   * @return true if checker should not test exprTree
   */
  protected final boolean shouldSkipUses(ExpressionTree exprTree) {
    // System.out.printf("shouldSkipUses: %s: %s%n", exprTree.getClass(), exprTree);
    if (atypeFactory.isUnreachable(exprTree)) {
      return true;
    }
    Element elm = TreeUtils.elementFromTree(exprTree);
    boolean shouldSkipUses = checker.shouldSkipUses(elm);
    if (showchecks && shouldSkipUses) {
      TypeMirror exprTypeMirror = TreeUtils.typeOf(exprTree);
      System.out.printf(
          "%s %s (at %s): actual tree = %s %s%n   type of tree: %s %s%n",
          this.getClass().getSimpleName(),
          "skipping test whether actual is a subtype of expected"
              + " because shouldSkipUses() returned true",
          fileAndLineNumber(exprTree),
          exprTree.getKind(),
          exprTree,
          exprTypeMirror.getKind(),
          exprTypeMirror.toString());
    }
    return shouldSkipUses;
  }

  // **********************************************************************
  // Overriding to avoid visit part of the tree
  // **********************************************************************

  /** Override Compilation Unit so we won't visit package names or imports. */
  @Override
  public Void visitCompilationUnit(CompilationUnitTree identifierTree, Void p) {
    Void r = scan(identifierTree.getPackageAnnotations(), p);
    // r = reduce(scan(identifierTree.getPackageName(), p), r);
    // r = reduce(scan(identifierTree.getImports(), p), r);
    r = reduce(scan(identifierTree.getTypeDecls(), p), r);
    return r;
  }
}
