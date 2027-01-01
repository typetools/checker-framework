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
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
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

  /**
   * For each lambda that is passed to a functional-interface parameter, the purity that the callee
   * requires of it. {@link #checkFunctionalArgument} records the requirement and {@link
   * #checkLambdaPurity} consumes it, so that each operation in the lambda's body is reported once,
   * against both the callee's requirement and those of the methods that the lambda implements. If
   * an override of {@link #checkLambdaPurity} or of {@link #visitLambdaExpression} does not consume
   * it, then {@link #checkUnconsumedFunctionalArgumentRequirements} does.
   */
  private final Map<LambdaExpressionTree, FunctionalArgumentRequirements>
      functionalArgumentRequirements = new HashMap<>();

  /**
   * The lambdas that {@link #checkFunctionalArgument} has added to {@link
   * #functionalArgumentRequirements} for the invocation whose arguments {@link
   * #recordFunctionalArguments} is checking, or null if it is checking none. This permits an
   * invocation to finish only its own requirements, without traversing those of the enclosing
   * invocations.
   */
  private @Nullable List<LambdaExpressionTree> lambdasRecordedByInvocation = null;

  /**
   * The purity that callees require of a lambda that is passed to a functional-interface parameter,
   * together with the purity of the lambda's body.
   *
   * @param bodyPurity the result of checking the purity of the lambda's body
   * @param requirements each callee that requires purity of the lambda, with the purity kinds that
   *     it requires; used to check the body and to name the callee in a diagnostic
   */
  private record FunctionalArgumentRequirements(
      PurityResult bodyPurity, Map<ExecutableElement, EnumSet<PurityKind>> requirements) {}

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

    checkInheritedImplementations(classTree);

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
   * <p>If {@code @SideEffectsOnly} is written on {@code elt}, this method does not infer
   * side-effect-freedom for it: writing both {@code @SideEffectsOnly} and {@code @SideEffectFree}
   * (or {@code @Pure}) on a method is an error ({@code purity.annotation.conflict}), and inferred
   * annotations count as written in the next round of inference. It still infers determinism for
   * such a method.
   *
   * @param purityKinds the set of purity kinds to use to infer the annotation
   * @param wpi the whole program inference instance to use to do the inferring
   * @param elt the element whose purity is being inferred
   */
  private void inferPurityAnno(
      EnumSet<PurityKind> purityKinds, WholeProgramInference wpi, ExecutableElement elt) {
    boolean sef = purityKinds.contains(PurityKind.SIDE_EFFECT_FREE);
    boolean det = purityKinds.contains(PurityKind.DETERMINISTIC);
    if (sef && !writtenPurityKinds(elt).contains(PurityKind.SIDE_EFFECT_FREE)) {
      AnnotationMirror seOnly = atypeFactory.getDeclAnnotation(elt, SideEffectsOnly.class);
      if (seOnly != null && atypeFactory.isDeclAnnotationWrittenOn(elt, seOnly)) {
        sef = false;
      }
    }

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

    /**
     * Returns true if the given purity kinds include a purity property that this violation lacks.
     *
     * @param kinds the purity kinds of a method
     * @return true if {@code kinds} includes a purity property that this violation lacks
     */
    private boolean isRequiredBy(EnumSet<PurityKind> kinds) {
      return switch (this) {
        case DETERMINISTIC -> kinds.contains(PurityKind.DETERMINISTIC);
        case SIDE_EFFECT_FREE -> kinds.contains(PurityKind.SIDE_EFFECT_FREE);
        case BOTH ->
            kinds.contains(PurityKind.DETERMINISTIC) || kinds.contains(PurityKind.SIDE_EFFECT_FREE);
      };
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
   * <p>Only a parameter whose declared type is a functional interface, or a type variable whose
   * upper bound is one, is checked. No implementation of {@code callee} can assume anything about
   * an argument to any other parameter, such as one whose type is a type variable with no
   * functional-interface upper bound or a varargs array; see {@link
   * PurityChecker#functionalParameterPurity}.
   *
   * <p>This method must be called before {@code args} are scanned, because {@link
   * #checkLambdaPurity}, which runs when a lambda argument is visited, reports the errors in the
   * lambda's body against the requirement that this method records. {@link #visitMethodInvocation}
   * and {@link #visitNewClass} call this method and then scan {@code args}. A subclass that calls
   * this method from elsewhere must do the same; otherwise, only the error at the argument is
   * reported, not the errors in the lambda's body.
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
    return kindsSafeToInfer(method, kinds, Collections.emptyList());
  }

  /**
   * Returns the purity kinds that whole-program inference can infer for {@code method}, as {@link
   * #kindsSafeToInfer(ExecutableElement, EnumSet)} does, but also treating each of {@code
   * overriderParamFunctions} as the functional method of a parameter of {@code method}. Such a
   * functional method is that of a parameter of an overrider of {@code method}, which inherits the
   * kinds inferred for {@code method}.
   *
   * @param method a method or constructor
   * @param kinds the purity kinds that might be inferred for {@code method}
   * @param overriderParamFunctions the functional methods of parameters that an overrider of {@code
   *     method} might have in place of parameters of {@code method}
   * @return the written kinds of {@code method}, plus the subset of {@code kinds} that calls to
   *     {@code method} and to such overriders would not newly require of arguments
   */
  private EnumSet<PurityKind> kindsSafeToInfer(
      ExecutableElement method,
      EnumSet<PurityKind> kinds,
      List<ExecutableElement> overriderParamFunctions) {
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    EnumSet<PurityKind> written = writtenPurityKinds(method);
    // A superset of `written`.
    EnumSet<PurityKind> alreadyRequired =
        PurityChecker.functionalParameterKinds(atypeFactory, method, env);
    List<ExecutableElement> paramFunctions = new ArrayList<>(overriderParamFunctions);
    for (int i = 0; i < method.getParameters().size(); i++) {
      ExecutableElement paramFunction = PurityChecker.parameterFunctionalMethod(method, i, env);
      if (paramFunction != null) {
        paramFunctions.add(paramFunction);
      }
    }
    EnumSet<PurityKind> result = EnumSet.copyOf(kinds);
    result.addAll(written);
    while (!result.equals(written)) {
      EnumSet<PurityKind> newlyRequired = EnumSet.noneOf(PurityKind.class);
      // A call to `method` would require what both `result` and the existing requirements require.
      // The existing requirements can cover a kind in `result`, as side-effect-freedom covers
      // determinism for an argument that returns no value.
      EnumSet<PurityKind> withAlreadyRequired = EnumSet.copyOf(result);
      withAlreadyRequired.addAll(alreadyRequired);
      for (ExecutableElement paramFunction : paramFunctions) {
        EnumSet<PurityKind> required =
            purityRequiredOfArgument(paramFunction, withAlreadyRequired, false);
        required.removeAll(purityRequiredOfArgument(paramFunction, alreadyRequired, false));
        newlyRequired.addAll(required);
      }
      // A written kind can be in `newlyRequired`, because a larger set of kinds can require less of
      // an argument:  for a functional method that returns no value, side-effect-freedom makes
      // determinism unnecessary.  For example, if `method` is written `@Deterministic` and inherits
      // `@SideEffectsOnly`, then `alreadyRequired` requires only side-effect-freedom of an
      // argument,
      // but `@Deterministic` alone requires determinism.  A written kind is in `alreadyRequired`,
      // against which calls are checked, so inferring it does not change what a call requires.
      // Retain it, so that inference does not contradict the written annotation.
      newlyRequired.removeAll(written);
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
      // The errors in the body say what violates the requirement, and the error at the argument
      // says which callee and parameter impose it.  `checkLambdaPurity`, which runs when the
      // lambda is visited after this method, reports the errors in the body.  It checks the body
      // against this requirement together with the requirements of the methods that the lambda
      // implements, so that each operation in the body is reported once, with a single message
      // that names `callee` among the methods that require the purity.  It reuses `r` rather than
      // checking the body again.
      FunctionalArgumentRequirements lambdaRequirements =
          functionalArgumentRequirements.get(lambda);
      if (lambdaRequirements == null) {
        lambdaRequirements = new FunctionalArgumentRequirements(r, new LinkedHashMap<>());
        functionalArgumentRequirements.put(lambda, lambdaRequirements);
        if (lambdasRecordedByInvocation != null) {
          lambdasRecordedByInvocation.add(lambda);
        }
      }
      lambdaRequirements
          .requirements()
          .merge(callee, EnumSet.copyOf(required), BaseTypeVisitor::unionOfPurityKinds);
      if (!r.isPure(required)) {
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
    } else {
      List<ExecutableElement> argFunctions =
          PurityChecker.implementationsOf(TreeUtils.typeOf(argument), paramFunction, env);
      if (argFunctions.isEmpty()) {
        // The argument is the null literal, or its type does not implement the parameter's
        // functional method (which javac has already reported).  There is nothing to check.
        return;
      }
      // The code that the argument runs has the purity of every method that it implements.
      argKinds = EnumSet.noneOf(PurityKind.class);
      for (ExecutableElement implemented : argFunctions) {
        argKinds.addAll(implementationPurityKinds(implemented));
      }
      ExecutableElement argFunction = argFunctions.get(0);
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
   * Returns true if the purity annotations of {@code method}, or of code that a call to {@code
   * method} runs, might hold only if the argument to {@code parameter} has the purity that {@link
   * PurityChecker#functionalParameterPurity} computes.
   *
   * <p>The Purity Checker verifies {@code method}'s body, and the body of every override of {@code
   * method}, under the assumption that the argument to {@code parameter} has that purity. For
   * example, in the body of a {@code @SideEffectFree} method, a call {@code f.apply(s)} to a
   * parameter {@code f} of type {@code Function} is treated as side-effect-free. A use of {@code
   * parameter} <em>relies on</em> the assumption if it might run the argument's implementation of
   * {@code parameterFunction}, so that an argument that lacks the purity might make the verified
   * annotations false. Calling {@code parameterFunction} on the parameter relies on the assumption,
   * as does passing the parameter to another method, which might call it.
   *
   * <p>The result is false only if the call runs {@code method}'s own body, its body is in source
   * code, and no use of {@code parameter} in that body relies on the assumption: the body uses
   * {@code parameter} only as an operand of a binary operator such as {@code ==}, as the
   * destination or the value of an assignment, as the value of a variable initializer or of a
   * return statement, or as the receiver of a call to, or the qualifier of a method reference to, a
   * method that cannot run the argument's implementation of {@code parameterFunction}, such as
   * {@code hashCode}. Each such use can also be a result expression of a conditional expression or
   * switch expression. (Storing the parameter in a variable does not rely on the assumption,
   * because the Purity Checker does not assume that a call through that variable is pure: it issues
   * an error at such a call.) The call runs {@code method}'s own body if {@code method} cannot be
   * overridden, if every receiver of the call is an instance of a final class that neither declares
   * nor inherits an override of {@code method} (a final class has no subclass that could override
   * it), or if the call is through a {@code super} method reference such as {@code super::m}, which
   * is not dispatched dynamically (JLS 15.13.3). Otherwise the result is true, because the body of
   * an override that the checker does not see might rely on the assumption.
   *
   * <p>The body might not have been attributed yet. In an unattributed body, every identifier that
   * has the name of {@code parameter}, other than the destination of an assignment, is treated as a
   * use that relies on the assumption.
   *
   * @param method a method or constructor
   * @param parameter a functional-interface parameter of {@code method}
   * @param parameterFunction the functional method of {@code parameter}'s type
   * @param receiverType a type that every receiver of the call has, or null if it is not known
   * @param isSuperReference true if the call is through a {@code super} method reference, which
   *     runs {@code method} itself rather than an override of it
   * @return true if the purity annotations of {@code method}, or of code that a call to {@code
   *     method} runs, might hold only if the argument to {@code parameter} has the computed purity
   */
  boolean mightRelyOnFunctionalParameter(
      ExecutableElement method,
      VariableElement parameter,
      ExecutableElement parameterFunction,
      @Nullable TypeMirror receiverType,
      boolean isSuperReference) {
    return mightRelyOnFunctionalParameter(
        method, parameter, parameterFunction, receiverType, false, isSuperReference);
  }

  /**
   * Returns true if the purity annotations of {@code method}, or of code that a call to {@code
   * method} runs, might hold only if the argument to {@code parameter} has the purity that {@link
   * PurityChecker#functionalParameterPurity} computes. See {@link
   * #mightRelyOnFunctionalParameter(ExecutableElement, VariableElement, ExecutableElement,
   * TypeMirror, boolean)}.
   *
   * <p>If {@code exactReceiverClass} is true, then every receiver of the call is an instance of the
   * class of {@code receiverType} itself, not of a subclass, as is the value of a class instance
   * creation expression such as {@code new Base()}. Then the call runs {@code method}'s own body if
   * that class neither declares nor inherits an override of {@code method}, even if the class is
   * not final.
   *
   * @param method a method or constructor
   * @param parameter a functional-interface parameter of {@code method}
   * @param parameterFunction the functional method of {@code parameter}'s type
   * @param receiverType a type that every receiver of the call has, or null if it is not known
   * @param exactReceiverClass true if every receiver of the call is an instance of exactly the
   *     class of {@code receiverType}
   * @param isSuperReference true if the call is through a {@code super} method reference, which
   *     runs {@code method} itself rather than an override of it
   * @return true if the purity annotations of {@code method}, or of code that a call to {@code
   *     method} runs, might hold only if the argument to {@code parameter} has the computed purity
   */
  boolean mightRelyOnFunctionalParameter(
      ExecutableElement method,
      VariableElement parameter,
      ExecutableElement parameterFunction,
      @Nullable TypeMirror receiverType,
      boolean exactReceiverClass,
      boolean isSuperReference) {
    if (!isSuperReference
        && isOverridable(method)
        && !isFinalClassImplementing(receiverType, method, exactReceiverClass)) {
      return true;
    }
    Boolean cached = bodyReliesOnFunctionalParameter.get(parameter);
    if (cached != null) {
      return cached;
    }
    if (!(atypeFactory.declarationFromElement(method) instanceof MethodTree methodTree)
        || methodTree.getBody() == null) {
      return true;
    }
    FunctionalParameterUseScanner scanner =
        new FunctionalParameterUseScanner(parameter, parameterFunction);
    scanner.scan(methodTree.getBody(), null);
    // A scan of an unattributed body treats more identifiers as uses than a scan of the attributed
    // body does, so only its negative result also holds once javac attributes the body.
    if (!scanner.found || !scanner.sawUnattributed) {
      bodyReliesOnFunctionalParameter.put(parameter, scanner.found);
    }
    return scanner.found;
  }

  /**
   * A cache for {@link #mightRelyOnFunctionalParameter}: maps a functional-interface parameter of a
   * method whose body is in source code to true if a use of the parameter in that body relies on
   * the purity of the argument. It holds no result that might change once javac attributes the
   * body. The functional method of the parameter's type is determined by the parameter.
   */
  private final Map<VariableElement, Boolean> bodyReliesOnFunctionalParameter = new HashMap<>();

  /**
   * Returns true if {@code method} can be overridden.
   *
   * @param method a method or constructor
   * @return true if {@code method} can be overridden
   */
  private static boolean isOverridable(ExecutableElement method) {
    return method.getKind() == ElementKind.METHOD
        && !ElementUtils.isStatic(method)
        && !method.getModifiers().contains(Modifier.PRIVATE)
        && !ElementUtils.isFinal(method)
        && !ElementUtils.isFinal(method.getEnclosingElement());
  }

  /**
   * Returns true if {@code type} is a final class whose implementation of {@code method} is {@code
   * method} itself, so that a call of {@code method} on a value of that type runs {@code method}'s
   * own body. A final class has no subclass that could override {@code method}, but the class or a
   * superclass between it and {@code method}'s class might override it.
   *
   * <p>If {@code type} is a type variable or a wildcard, its upper bound is used: every value of a
   * type variable whose upper bound is a final class is an instance of that class. If the type is
   * an intersection type, such as the upper bound of {@code T extends Fixed & Serializable}, then
   * its final class bound, if any, is used: every value of the intersection type is an instance of
   * that class.
   *
   * @param type a type, or null
   * @param method a method that is a member of {@code type}'s supertypes
   * @param exactClass true if every value of {@code type} is an instance of exactly the class of
   *     {@code type}, as the value of a class instance creation expression is; then the class need
   *     not be final
   * @return true if {@code type} is a final class that does not override {@code method}
   */
  private boolean isFinalClassImplementing(
      @Nullable TypeMirror type, ExecutableElement method, boolean exactClass) {
    if (type != null) {
      type = TypesUtils.upperBound(type);
    }
    if (type instanceof IntersectionType intersection) {
      type = null;
      for (TypeMirror bound : intersection.getBounds()) {
        if (bound instanceof DeclaredType boundType
            && !boundType.asElement().getKind().isInterface()
            && ElementUtils.isFinal(boundType.asElement())) {
          type = bound;
          break;
        }
      }
    }
    if (!(type instanceof DeclaredType declaredType)
        || declaredType.asElement().getKind().isInterface()
        || !(exactClass || ElementUtils.isFinal(declaredType.asElement()))) {
      return false;
    }
    TypeElement classElt = (TypeElement) declaredType.asElement();
    for (ExecutableElement member : ElementFilter.methodsIn(elements.getAllMembers(classElt))) {
      if (!member.equals(method) && elements.overrides(member, method, classElt)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Checks that every call that can run {@code implementation} through one of {@code declarations}
   * guarantees, of the code that it passes to each functional-interface parameter of {@code
   * implementation}, the purity that {@code implementation}'s body assumes of it. That is the
   * purity that {@link PurityChecker#functionalParameterPurity} computes, less the purity that
   * every call to the parameter's functional method has regardless of the argument: the purity of
   * the functional method's own annotations and of the command-line assumptions such as {@code
   * -AassumeSideEffectFree}.
   *
   * <p>Under {@code -Ainfer}, the result determines what whole-program inference records, so the
   * command-line assumptions are not subtracted. Otherwise, an assumption could hide a requirement
   * on a callback, and inference could record a purity annotation that a later run without the
   * assumption would not justify.
   *
   * <p>{@link PurityChecker#functionalParameterPurity} accounts for each declaration that {@code
   * implementation} overrides. This method is for the other ways that a call through a functional
   * method can run {@code implementation}: as a method reference, or as a method that a class
   * inherits and that implements the functional method only in that class.
   *
   * <p>Each call checks its arguments against the declaration that it invokes. The arguments
   * themselves have the declaration's parameter types as members of the type through which the call
   * is made, which can be more specific.
   *
   * @param reportTree the tree at which to report an error
   * @param implementation the method that a call through any of {@code declarations} runs
   * @param declarations the methods through which a call can run {@code implementation}, starting
   *     with the functional method that {@code implementation} implements
   * @param offset the index of the functional method's parameter that corresponds to {@code
   *     implementation}'s first parameter: 1 for an unbound method reference such as {@code C::m},
   *     whose functional method's first parameter is the receiver, and 0 otherwise
   * @param receiverType a type that every receiver of a call to {@code implementation} has, or null
   *     if it is not known
   * @param exactReceiverClass true if every receiver of a call to {@code implementation} is an
   *     instance of exactly the class of {@code receiverType}; see {@link
   *     #mightRelyOnFunctionalParameter(ExecutableElement, VariableElement, ExecutableElement,
   *     TypeMirror, boolean, boolean)}
   * @param isSuperReference true if the call is through a {@code super} method reference, which
   *     runs {@code implementation} itself rather than an override of it
   * @param messageKey the key of the error message to report, or null to report no error
   * @return the purity kinds that {@code implementation}'s body assumes of some
   *     functional-interface argument but that some call might not guarantee of it; empty if every
   *     call guarantees what the body assumes. An error is reported (when {@code messageKey} is
   *     non-null) exactly when the result is non-empty.
   */
  EnumSet<PurityKind> checkImplementationFunctionalParameters(
      Tree reportTree,
      ExecutableElement implementation,
      List<CallableDeclaration> declarations,
      int offset,
      @Nullable TypeMirror receiverType,
      boolean exactReceiverClass,
      boolean isSuperReference,
      @Nullable @CompilerMessageKey String messageKey) {
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    EnumSet<PurityKind> result = EnumSet.noneOf(PurityKind.class);
    if (PurityChecker.functionalParameterKinds(atypeFactory, implementation, env).isEmpty()) {
      // The implementation assumes nothing of its functional-interface arguments.
      return result;
    }
    List<? extends VariableElement> params = implementation.getParameters();
    for (int i = 0; i < params.size(); i++) {
      ExecutableElement parameterFunction =
          PurityChecker.parameterFunctionalMethod(implementation, i, env);
      if (parameterFunction == null) {
        continue;
      }
      EnumSet<PurityKind> assumed =
          PurityChecker.functionalParameterPurity(
              atypeFactory, implementation, i, parameterFunction, env);
      if (infer) {
        // Like `inferMethodReferencePurity`, ignore the -Aassume* command-line options.
        EnumSet<PurityKind> intrinsic = PurityUtils.getPurityKinds(atypeFactory, parameterFunction);
        PurityUtils.addDeterminismOfVoidCall(intrinsic, parameterFunction.getReturnType());
        assumed.removeAll(intrinsic);
      } else {
        assumed.removeAll(implementationPurityKinds(parameterFunction));
      }
      if (assumed.isEmpty()) {
        continue;
      }
      // Whether the body might rely on the parameter; computed when first needed.
      @Nullable Boolean mightRely = null;
      boolean reported = false;
      for (CallableDeclaration callable : declarations) {
        ExecutableElement declaration = callable.declaration();
        int declarationIndex = i + offset;
        if (declarationIndex >= declaration.getParameters().size()) {
          continue;
        }
        // Use the parameter's type in the type through which the call is made, such as the
        // functional interface type that a method reference implements, so that a type argument
        // such as the `SafeCallback` of `Target<SafeCallback>` supplies the purity of its
        // functional method.
        ExecutableType declarationType =
            (ExecutableType) types.asMemberOf(callable.receiverType(), declaration);
        EnumSet<PurityKind> provided =
            PurityChecker.guaranteedFunctionalArgumentPurity(
                atypeFactory,
                declaration,
                declarationIndex,
                declarationType.getParameterTypes().get(declarationIndex),
                parameterFunction,
                env);
        if (provided.containsAll(assumed)) {
          continue;
        }
        if (mightRely == null) {
          mightRely =
              mightRelyOnFunctionalParameter(
                  implementation,
                  params.get(i),
                  parameterFunction,
                  receiverType,
                  exactReceiverClass,
                  isSuperReference);
        }
        if (!mightRely) {
          break;
        }
        EnumSet<PurityKind> missing = EnumSet.copyOf(assumed);
        missing.removeAll(provided);
        result.addAll(missing);
        // The error message names the first declaration whose calls lack the guarantee.
        if (messageKey != null && !reported) {
          reported = true;
          checker.reportErrorOnce(
              reportTree,
              messageKey,
              params.get(i).getSimpleName(),
              ElementUtils.getSimpleDescription(implementation),
              purityKindsToString(assumed),
              ElementUtils.getSimpleDescription(declaration),
              purityKindsToString(provided));
        }
      }
    }
    return result;
  }

  /**
   * Checks that every call that can run the method that {@code memberTree} refers to, through
   * {@code memberTree}, guarantees, of the code that it passes to each functional-interface
   * parameter of the referenced method, the purity that the referenced method's body assumes of it;
   * see {@link #checkImplementationFunctionalParameters}.
   *
   * @param memberTree a method reference
   * @param declarations the methods through which a call can run the referenced method, as computed
   *     by {@link #callableDeclarationsThatRun}
   * @param messageKey the key of the error message to report, or null to report no error
   * @return the purity kinds that the referenced method's body assumes of some functional-interface
   *     argument but that some call might not guarantee of it
   */
  EnumSet<PurityKind> checkMethodReferenceFunctionalParameters(
      MemberReferenceTree memberTree,
      List<CallableDeclaration> declarations,
      @Nullable @CompilerMessageKey String messageKey) {
    MemberReferenceKind kind = MemberReferenceKind.getMemberReferenceKind(memberTree);
    if (kind == MemberReferenceKind.ARRAY_CTOR) {
      // An array constructor has no functional-interface parameter.
      return EnumSet.noneOf(PurityKind.class);
    }
    // A `super` method reference runs the referenced method itself, not an override of it.
    boolean isSuperReference = kind == MemberReferenceKind.SUPER;
    // The index of the functional method's parameter that corresponds to the referenced method's
    // first parameter.  It is 1 for an unbound method reference such as `Collection::clear`, whose
    // functional method's first parameter is the referenced method's receiver.
    int offset = kind.isUnbound() ? 1 : 0;
    ReferenceReceiver receiver = referenceReceiver(memberTree, declarations);
    return checkImplementationFunctionalParameters(
        memberTree,
        TreeUtils.elementFromUse(memberTree),
        declarations,
        offset,
        receiver.type(),
        receiver.exactClass(),
        isSuperReference,
        messageKey);
  }

  /**
   * The receiver of a call through a method reference.
   *
   * @param type a type that every receiver of a call through the method reference has
   * @param exactClass true if every receiver is an instance of exactly the class of {@code type}
   */
  record ReferenceReceiver(TypeMirror type, boolean exactClass) {}

  /**
   * Returns the receiver of a call through {@code memberTree}.
   *
   * <p>The receiver of a call through a bound reference is the value of the qualifier expression.
   * That of an unbound reference is the functional method's first argument, which has the type that
   * the qualifier names and also the type of that parameter. The receiver of a bound reference
   * whose qualifier is a class instance creation expression, as in {@code new Base()::m}, is an
   * instance of exactly the created class, which might be an anonymous class. A reference cast, as
   * in {@code ((Base) new Sub())::m}, does not change the object, so the created class is that of
   * the operand of the cast, not the cast type.
   *
   * @param memberTree a method reference
   * @param declarations the methods through which a call can run the referenced method, as computed
   *     by {@link #callableDeclarationsThatRun}
   * @return the receiver of a call through {@code memberTree}
   */
  ReferenceReceiver referenceReceiver(
      MemberReferenceTree memberTree, List<CallableDeclaration> declarations) {
    TypeMirror receiverType = TreeUtils.typeOf(memberTree.getQualifierExpression());
    if (MemberReferenceKind.getMemberReferenceKind(memberTree).isUnbound()) {
      return new ReferenceReceiver(unboundReceiverType(declarations, receiverType), false);
    } else if (TreeUtils.withoutParensOrReferenceCasts(memberTree.getQualifierExpression())
        instanceof NewClassTree newClass) {
      return new ReferenceReceiver(TreeUtils.typeOf(newClass), true);
    }
    return new ReferenceReceiver(receiverType, false);
  }

  /**
   * Returns a type that every receiver of a call through an unbound method reference has. The
   * receiver is the first argument of the call, so it has the type of the first parameter of every
   * method through which a call can run the method reference, as a member of the type through which
   * the call is made. If those types all have the same erasure, the result is the first of them,
   * which can be more specific than the type that the qualifier names: for example, a final
   * subclass of the class that declares the referenced method. Otherwise the result is {@code
   * qualifierType}.
   *
   * @param declarations the methods through which a call can run the referenced method
   * @param qualifierType the type that the method reference's qualifier names
   * @return a type that every receiver of a call through the method reference has
   */
  private TypeMirror unboundReceiverType(
      List<CallableDeclaration> declarations, TypeMirror qualifierType) {
    @Nullable TypeMirror result = null;
    for (CallableDeclaration callable : declarations) {
      List<? extends TypeMirror> parameterTypes =
          ((ExecutableType) types.asMemberOf(callable.receiverType(), callable.declaration()))
              .getParameterTypes();
      if (parameterTypes.isEmpty()) {
        return qualifierType;
      }
      TypeMirror first = parameterTypes.get(0);
      if (result == null) {
        result = first;
      } else if (!types.isSameType(types.erasure(result), types.erasure(first))) {
        return qualifierType;
      }
    }
    return result == null ? qualifierType : result;
  }

  /**
   * A method through which a call can run an implementation, together with the type through which
   * such a call is made.
   *
   * @param declaration a method that a call might invoke
   * @param receiverType a type of which {@code declaration} is a member, and that every receiver of
   *     such a call has
   */
  record CallableDeclaration(ExecutableElement declaration, DeclaredType receiverType) {}

  /**
   * Checks each method that {@code classTree} inherits from a superclass and that implements an
   * interface method only in {@code classTree}, as in {@code class Sub extends Base implements I
   * {}}. The inherited method does not override the interface method, so neither {@link
   * #checkPurityAnnotations} nor {@link PurityChecker#functionalParameterPurity} accounts for it.
   * Two properties are checked:
   *
   * <ul>
   *   <li>The inherited method must be at least as pure as the interface method and each method
   *       that the interface method overrides, because a call through any of them can run it. This
   *       also justifies the purity that {@link PurityChecker#implementationsOf} credits to an
   *       object's implementation of a functional method.
   *   <li>A call through the interface method must guarantee what the inherited method's body
   *       assumes of its functional-interface arguments.
   * </ul>
   *
   * <p>An interface method that the inherited method already implements as a member of the direct
   * superclass is not considered, because it was checked at the inherited method's declaration or
   * for the superclass's declaration. An interface method that the superclass has, but that the
   * inherited method implements only with the type arguments that {@code classTree} gives the
   * superclass, or only as a member of the raw superclass type, is considered.
   *
   * <p>Under {@code -Ainfer}, reports no error, but instead records in whole-program inference the
   * purity of the interface method and of each method that it overrides, as constrained by the
   * purity of the inherited method, just as for a method reference to the inherited method. (The
   * inheritance of a method that the inherited method already implements in the superclass is
   * accounted for when the inherited method's declaration or the superclass's declaration is
   * visited.) Otherwise, inference could infer that the interface method is purer than the
   * inherited method, and a later checking run would report {@code purity.inherited}. If a call
   * through one of those methods might not guarantee a purity kind that the inherited method's body
   * assumes of its functional-interface arguments, then the inherited method's purity of that kind
   * does not hold for such a call, so it is treated as lacking that kind.
   *
   * <p>The methods through which a call can run an inherited method are collected from all the
   * interfaces together, so an interface method and a method that it overrides yield at most one
   * error for the same missing purity.
   *
   * @param classTree a class declaration
   */
  protected void checkInheritedImplementations(ClassTree classTree) {
    if (!checkPurityAnnotations && !infer) {
      return;
    }
    TypeElement classElt = TreeUtils.elementFromDeclaration(classTree);
    if (classElt == null
        || classElt.getKind().isInterface()
        || !(classElt.getSuperclass() instanceof DeclaredType superclassType)) {
      return;
    }
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    TypeElement superclassElt = (TypeElement) superclassType.asElement();
    Set<TypeElement> superclassSupertypes =
        new HashSet<>(ElementUtils.getAllSupertypes(superclassElt, env));
    // An interface of the superclass needs to be considered only if some type parameter is in
    // scope in the superclass's declaration, so that the superclass type is parameterized or raw.
    // Then a method that the superclass inherits might implement the interface's method only with
    // the type arguments that classTree supplies, as `Base<T>.run(IntSupplier, T)` does
    // `Weak.run(IntSupplier, String)` in `class Sub extends Mid<String>`, where
    // `abstract class Mid<T> extends Base<T> implements Weak`.  The type arguments might be those
    // of an enclosing type, as in `class Sub extends Outer<String>.Mid`, where `Mid` is an inner
    // class of `Outer<T>` and extends `Base<T>`.  Likewise, the inherited method might implement
    // the interface's method only as an erased member of a raw superclass, as `Base<T>.run(T)`
    // does `Weak.run(Object)` in `class Sub extends Mid`.
    boolean superclassMightBeSpecialized = TypesUtils.isGenericOrEnclosedByGeneric(superclassElt);
    List<TypeElement> interfaces = new ArrayList<>();
    for (TypeElement supertype : ElementUtils.getAllSupertypes(classElt, env)) {
      if (supertype.getKind().isInterface()
          && (superclassMightBeSpecialized || !superclassSupertypes.contains(supertype))) {
        interfaces.add(supertype);
      }
    }
    if (interfaces.isEmpty()) {
      return;
    }
    Elements elements = env.getElementUtils();
    for (ExecutableElement inherited : inheritedImplementations(classElt)) {
      // The methods through which a call can run the inherited method, for every interface at
      // once, so that an interface method and a method that it overrides, both of which the
      // inherited method implements, yield one error rather than one for each.  Omit a method that
      // the inherited method already implements in the superclass:  it was checked against the
      // inherited method's declaration or in the superclass's declaration.
      Set<ExecutableElement> methods = new LinkedHashSet<>();
      for (TypeElement iface : interfaces) {
        for (ExecutableElement interfaceMethod :
            ElementFilter.methodsIn(iface.getEnclosedElements())) {
          if (elements.overrides(inherited, interfaceMethod, classElt)
              && !implementsInSuperclass(
                  inherited, interfaceMethod, superclassElt, superclassSupertypes, elements)) {
            methods.add(interfaceMethod);
            for (ExecutableElement overridden :
                ElementUtils.getOverriddenMethods(interfaceMethod, types)) {
              if (!implementsInSuperclass(
                  inherited, overridden, superclassElt, superclassSupertypes, elements)) {
                methods.add(overridden);
              }
            }
          }
        }
      }
      if (methods.isEmpty()) {
        continue;
      }
      // A call through any of these methods is made on an instance of classElt.
      DeclaredType classType = (DeclaredType) classElt.asType();
      List<CallableDeclaration> declarations = new ArrayList<>(methods.size());
      for (ExecutableElement method : methods) {
        declarations.add(new CallableDeclaration(method, classType));
      }
      boolean assumesFunctionalArguments =
          !PurityChecker.functionalParameterKinds(atypeFactory, inherited, env).isEmpty();
      if (infer) {
        // Like `inferMethodReferencePurity`, ignore the -Aassume* command-line options.
        // If the purity of `inherited` has not been inferred yet, this records too little purity
        // for `methods`.  That is not permanent:  each round of inference computes purity anew, so
        // a later round uses the purity that an earlier round inferred for `inherited`.
        EnumSet<PurityKind> inheritedKinds = PurityUtils.getPurityKinds(atypeFactory, inherited);
        // The inherited method's purity holds only for arguments that have the purity that its body
        // assumes of them.  If a call through one of the methods does not guarantee a kind of that
        // purity, then the inherited method's purity of that kind says nothing about the call.
        if (assumesFunctionalArguments) {
          inheritedKinds.removeAll(
              checkImplementationFunctionalParameters(
                  classTree, inherited, declarations, 0, classType, false, false, null));
        }
        inferFunctionalMethodPurity(new ArrayList<>(methods), inheritedKinds, classTree);
        continue;
      }
      checkInheritedImplementationPurity(classTree, inherited, methods);
      if (assumesFunctionalArguments) {
        checkImplementationFunctionalParameters(
            classTree,
            inherited,
            declarations,
            0,
            classType,
            false,
            false,
            "purity.inherited.functional.parameter");
      }
    }
  }

  /**
   * Returns the concrete instance methods that {@code classElt} inherits from its superclasses,
   * including {@code Object}.
   *
   * @param classElt a class
   * @return the concrete instance methods that {@code classElt} inherits from its superclasses
   */
  private Set<ExecutableElement> inheritedImplementations(TypeElement classElt) {
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    Elements elements = env.getElementUtils();
    // The methods that `classElt` declares or inherits from a superclass.
    Set<ExecutableElement> classMethods = new LinkedHashSet<>();
    for (ExecutableElement method : ElementFilter.methodsIn(elements.getAllMembers(classElt))) {
      if (!method.getEnclosingElement().getKind().isInterface()) {
        classMethods.add(method);
      }
    }
    // `getAllMembers` omits a method of Object that an interface of `classElt` redeclares, even if
    // `classElt` inherits its implementation from Object.
    Element objectElt = TypesUtils.getObjectTypeMirror(env).asElement();
    for (ExecutableElement objectMethod :
        ElementFilter.methodsIn(objectElt.getEnclosedElements())) {
      if (objectMethod.getModifiers().contains(Modifier.PUBLIC)
          && classMethods.stream()
              .noneMatch(method -> elements.overrides(method, objectMethod, classElt))) {
        classMethods.add(objectMethod);
      }
    }
    classMethods.removeIf(method ->
        method.getEnclosingElement().equals(classElt)
            || method.getModifiers().contains(Modifier.STATIC)
            || method.getModifiers().contains(Modifier.ABSTRACT));
    return classMethods;
  }

  /**
   * Returns true if {@code inherited} is {@code method} or implements it already as a member of
   * {@code superclass}. Then {@code inherited}'s relationship to {@code method} was checked at
   * {@code inherited}'s declaration, if {@code inherited} overrides {@code method}, or by {@link
   * #checkInheritedImplementations} for the declaration of {@code superclass} or of one of its
   * superclasses.
   *
   * @param inherited a method that a class inherits from {@code superclass}
   * @param method a method of an interface
   * @param superclass the direct superclass of the class
   * @param superclassSupertypes all the supertypes of {@code superclass}
   * @param elements the element utilities
   * @return true if {@code inherited} is {@code method} or implements it as a member of {@code
   *     superclass}
   */
  private static boolean implementsInSuperclass(
      ExecutableElement inherited,
      ExecutableElement method,
      TypeElement superclass,
      Set<TypeElement> superclassSupertypes,
      Elements elements) {
    return inherited.equals(method)
        || (superclassSupertypes.contains(method.getEnclosingElement())
            && elements.overrides(inherited, method, superclass));
  }

  /**
   * Checks that {@code inherited} side-effects no more than the {@code @SideEffectsOnly} annotation
   * of each of {@code declarations} permits, as {@link OverrideChecker} does for an overriding
   * method. Like that check, this one does nothing unless {@code -AcheckPurityAnnotations} itself
   * is supplied, and it ignores a declaration whose class is skipped by {@code -AskipUses} or
   * {@code -AonlyUses}.
   *
   * @param classTree the declaration of the class that inherits {@code inherited}
   * @param inherited a concrete method that the class inherits from a superclass
   * @param declarations interface methods that {@code inherited} implements in the class
   */
  private void checkInheritedImplementationSideEffectsOnly(
      ClassTree classTree, ExecutableElement inherited, Set<ExecutableElement> declarations) {
    if (!checkPurityAnnotationsOption
        || implementationPurityKinds(inherited).contains(PurityKind.SIDE_EFFECT_FREE)) {
      return;
    }
    for (ExecutableElement declaration : declarations) {
      if (PurityUtils.isSideEffectFree(atypeFactory, declaration)) {
        // A `purity.inherited` error has been reported.  Making `inherited` side-effect-free, as
        // that error requires, also satisfies every `@SideEffectsOnly` annotation.
        return;
      }
    }
    TypeElement classElt = TreeUtils.elementFromDeclaration(classTree);
    assert classElt != null
        : "@AssumeAssertion(nullness): the caller found the class's inherited methods";
    // The requirements that have been checked.  An interface method that inherits its annotation
    // from a method that it overrides imposes the same requirement as that method.
    Set<Map<ExecutableElement, List<String>>> checked = new HashSet<>();
    for (ExecutableElement declaration : declarations) {
      if (checker.shouldSkipUses(declaration)) {
        continue;
      }
      Map<ExecutableElement, List<String>> permitted =
          atypeFactory.getSideEffectsOnlyExpressionMap(declaration);
      if (permitted == null || !checked.add(permitted)) {
        continue;
      }
      for (String sideEffect :
          OverrideChecker.forbiddenSideEffects(this, inherited, classElt.asType(), permitted)) {
        checker.reportErrorOnce(
            classTree,
            "purity.sideeffectsonly.inherited",
            descriptionWithParameterTypes(inherited),
            descriptionWithParameterTypes(declaration),
            sideEffect,
            OverrideChecker.sideEffectsOnlyToString(
                atypeFactory.getSideEffectsOnlyExpressionMap(inherited)),
            OverrideChecker.sideEffectsOnlyToString(permitted));
      }
    }
  }

  /**
   * Checks that {@code inherited} is at least as pure as each of {@code declarations}, through any
   * of which a call can run it. Reports an error for each declaration that requires a purity kind
   * that {@code inherited} lacks, except a declaration whose missing kinds are among those of
   * another reported declaration. Thus, the errors together name every missing kind, and no error
   * is redundant.
   *
   * <p>Like the check of an overriding method's body against the purity annotations that it
   * inherits, this check is performed even if a declaration's class is in {@code -AskipUses}. That
   * option suppresses checks of uses of a type, but the purity of the code that implements a method
   * is not a use of the type that declares the method.
   *
   * <p>Also checks {@code inherited} against the declarations' {@code @SideEffectsOnly}
   * annotations; see {@link #checkInheritedImplementationSideEffectsOnly}.
   *
   * @param classTree the declaration of the class that inherits {@code inherited}
   * @param inherited a concrete method that the class inherits from a superclass
   * @param declarations interface methods that {@code inherited} implements in the class
   */
  private void checkInheritedImplementationPurity(
      ClassTree classTree, ExecutableElement inherited, Set<ExecutableElement> declarations) {
    EnumSet<PurityKind> inheritedPurity = implementationPurityKinds(inherited);
    // The declarations to report, each paired with the purity kinds that it requires and
    // `inherited` lacks.  No element's kinds are a subset of another element's kinds.
    Map<ExecutableElement, EnumSet<PurityKind>> toReport = new LinkedHashMap<>();
    for (ExecutableElement declaration : declarations) {
      EnumSet<PurityKind> missing = PurityUtils.getPurityKinds(atypeFactory, declaration);
      missing.removeAll(inheritedPurity);
      if (missing.isEmpty()
          || toReport.values().stream().anyMatch(kinds -> kinds.containsAll(missing))) {
        continue;
      }
      toReport.values().removeIf(missing::containsAll);
      toReport.put(declaration, missing);
    }
    for (ExecutableElement declaration : toReport.keySet()) {
      EnumSet<PurityKind> required = PurityUtils.getPurityKinds(atypeFactory, declaration);
      checker.reportErrorOnce(
          classTree,
          "purity.inherited",
          descriptionWithParameterTypes(inherited),
          descriptionWithParameterTypes(declaration),
          purityKindsToString(inheritedPurity),
          purityKindsToString(required));
    }
    checkInheritedImplementationSideEffectsOnly(classTree, inherited, declarations);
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
   * Returns true if a call to {@code paramFunction} on the object that {@code code} evaluates to
   * runs {@code code}. That is so if {@code paramFunction} is, or is overridden by, one of the
   * methods that {@link #methodsThatRun} returns for {@code code}: its functional method, or a
   * method that is override-equivalent to it, such as {@code A.get} for {@code (B & A) () -> "ok"}.
   * It is not so if {@code paramFunction} is implemented by a separate default method.
   *
   * @param code a lambda expression or method reference
   * @param paramFunction the functional method of a parameter's type
   * @param env the processing environment
   * @return true if {@code code} implements {@code paramFunction}
   */
  private boolean implementsFunction(
      ExpressionTree code, ExecutableElement paramFunction, ProcessingEnvironment env) {
    TypeMirror functionalType = PurityChecker.functionalInterfaceType(TreeUtils.typeOf(code), env);
    if (functionalType == null) {
      return true;
    }
    for (ExecutableElement method :
        methodsThatRun(code, TypesUtils.findFunction(functionalType, env))) {
      if (PurityChecker.isSameOrOverrides(method, paramFunction, env)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns a description of the given method, including its parameter types.
   *
   * <p>If an error is reported at a class rather than at a method, its message needs the parameter
   * types. Otherwise, the messages for two overloads would be identical, and {@code
   * reportErrorOnce()} would discard one of them.
   *
   * @param method a method, not a constructor
   * @return the simple name of the enclosing type, the method name, and the simple names of the
   *     parameter types
   */
  private static String descriptionWithParameterTypes(ExecutableElement method) {
    return ElementUtils.getSimpleDescription((TypeElement) method.getEnclosingElement())
        + "."
        + ElementUtils.getSimpleSignature(method);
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
   * <p>If the method reference is {@code f::apply}, where {@code f} is an effectively final
   * functional-interface parameter of the enclosing method and {@code apply} is the functional
   * method of {@code f}'s type, then the result also includes the purity that the enclosing method
   * promises for {@code f}: every caller of that method was required to check the code that {@code
   * f} denotes. See {@link PurityChecker#functionalParameterCallPurity}. This is the same purity
   * that a lambda {@code x -> f.apply(x)} is credited with.
   *
   * @param memberReference a method reference within the code that this visitor is visiting
   * @return the purity kinds of the method that {@code memberReference} refers to
   */
  EnumSet<PurityKind> implementationPurityKinds(MemberReferenceTree memberReference) {
    ExecutableElement referenced = TreeUtils.elementFromUse(memberReference);
    EnumSet<PurityKind> result = referencedMethodPurityKinds(memberReference);
    result.addAll(
        PurityChecker.functionalParameterCallPurity(
            atypeFactory,
            memberReference.getQualifierExpression(),
            referenced,
            TreePathUtil.enclosingMethod(getCurrentPath()),
            atypeFactory.getProcessingEnv()));
    return addAssumedPurityKinds(result, referenced);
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
   * The methods that require the purity of the lambda body whose purity errors are being reported,
   * each with its purity kinds; or an empty map if no lambda body's errors are being reported. Set
   * by {@link #reportLambdaPurityErrors} for the duration of its call to {@link
   * #reportPurityErrors(PurityResult, EnumSet)}, so that the latter can pass them to {@link
   * #reportPurityErrors(PurityResult, EnumSet, Map)}.
   */
  private Map<ExecutableElement, EnumSet<PurityKind>> lambdaPurityRequirements =
      Collections.emptyMap();

  /**
   * Reports errors found during purity checking of a method body or a lambda body.
   *
   * <p>This method calls {@link #reportPurityErrors(PurityResult, EnumSet, Map)}. For a lambda
   * body, it passes the methods that require the lambda's purity, so that each error message names
   * them. Overriding either method customizes the reporting of every purity error.
   *
   * @param result the result of the purity analysis
   * @param expectedKinds the expected purity for the checked code
   */
  protected void reportPurityErrors(PurityResult result, EnumSet<PurityKind> expectedKinds) {
    reportPurityErrors(result, expectedKinds, lambdaPurityRequirements);
  }

  /**
   * Reports errors found during purity checking of a method body or a lambda body. Each error
   * message names the methods in {@code requirements} that require a purity kind that the reported
   * operation violates.
   *
   * <p>For a lambda body, {@code requirements} holds all the purity requirements collected for the
   * lambda, not only those that the body violates: an entry might require no purity kind, or only
   * kinds that the body has. An overriding method should not assume that every entry caused an
   * error.
   *
   * <p>An overriding method that delegates to the superclass for default reporting must call this
   * method, not {@link #reportPurityErrors(PurityResult, EnumSet)}, which calls this method.
   *
   * @param result the result of the purity analysis
   * @param expectedKinds the expected purity for the checked code
   * @param requirements each method through which a call can run the lambda whose body is checked,
   *     and each callee that requires purity of the lambda, with the purity kinds that it requires;
   *     or an empty map to name no method. Together the methods require {@code expectedKinds}, but
   *     an individual method might not require a given kind, and its set might even be empty, as
   *     for an unannotated functional method such as {@code Function.apply}. An error message for a
   *     kind names only the methods whose set contains that kind. Used for diagnostics.
   */
  protected void reportPurityErrors(
      PurityResult result,
      EnumSet<PurityKind> expectedKinds,
      Map<ExecutableElement, EnumSet<PurityKind>> requirements) {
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
        reportPurityError(violation, r, requirements);
      }
      if (violations.contains(PurityKind.SIDE_EFFECT_FREE)) {
        for (ImpurityReason r : result.getNotSEFreeReasons()) {
          reportPurityError(PurityViolation.SIDE_EFFECT_FREE, r, requirements);
        }
      }
      if (violations.contains(PurityKind.DETERMINISTIC)) {
        for (ImpurityReason r : result.getNotDetReasons()) {
          reportPurityError(PurityViolation.DETERMINISTIC, r, requirements);
        }
      }
    }
  }

  /**
   * Reports a single purity error.
   *
   * @param violation the purity property that the method was required to have, but does not have
   * @param r the result to report
   * @param requirements methods whose purity annotations require the purity property, each with its
   *     purity kinds, or an empty map to name no method; used for diagnostics
   */
  private void reportPurityError(
      PurityViolation violation,
      ImpurityReason r,
      Map<ExecutableElement, EnumSet<PurityKind>> requirements) {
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
            violation.purityAdjective,
            requiredBy(violation, requirements)
          };
    } else {
      args = new Object[] {violation.purityAdjective, requiredBy(violation, requirements)};
    }
    // The same tree can be checked more than once:  an initializer is checked as part of every
    // constructor that runs it.
    checker.reportErrorOnce(tree, msgKey, args);
  }

  /**
   * Returns the text that ends a purity error message, naming the methods in {@code requirements}
   * that require a purity kind of {@code violation}, as in " (required by SefFunc.doNothing)". A
   * purity error message's last argument is this text. A message whose key a checker defines (see
   * {@link #customPurityMessageKey}) can omit it.
   *
   * <p>If two of the named methods have the same description, as overloads of a method do, then the
   * description of each of them includes its parameter types, as in " (required by
   * Callback.run(String), Callback.run(Plain))". If those descriptions are still the same, because
   * distinct parameter types have the same simple name, then they use qualified names, as in
   * "Callback.run(a.X)". If those descriptions are still the same, because distinct declaring types
   * have the same simple name, then they also qualify the declaring type, as in
   * "a.Callback.run(java.lang.String)". If those descriptions are still the same, because distinct
   * type variables have the same name, then they use the erasures of the parameter types, as in
   * "a.Callback.run(java.lang.Runnable)" and "a.Callback.run(a.Marker)".
   *
   * @param violation a purity property that the checked code was required to have, but does not
   * @param requirements methods whose purity annotations require purity properties, each with its
   *     purity kinds, or an empty map to name no method
   * @return the text that names the methods that require a purity kind of {@code violation}, or the
   *     empty string if there are none
   */
  private String requiredBy(
      PurityViolation violation, Map<ExecutableElement, EnumSet<PurityKind>> requirements) {
    List<ExecutableElement> requiringMethods = new ArrayList<>();
    for (Map.Entry<ExecutableElement, EnumSet<PurityKind>> entry : requirements.entrySet()) {
      if (violation.isRequiredBy(entry.getValue())) {
        requiringMethods.add(entry.getKey());
      }
    }
    // The method might be a constructor that a lambda is passed to.
    List<String> descriptions =
        CollectionsP.mapList(
            m -> ElementUtils.getSimpleDescription(m).toString(), requiringMethods);
    List<String> withSimpleParamTypes = new ArrayList<>(descriptions);
    for (int i = 0; i < descriptions.size(); i++) {
      if (!isUnique(descriptions, i)) {
        withSimpleParamTypes.set(
            i, descriptions.get(i) + parameterTypes(requiringMethods.get(i), false));
      }
    }
    List<String> withQualifiedParamTypes = new ArrayList<>(withSimpleParamTypes);
    for (int i = 0; i < withSimpleParamTypes.size(); i++) {
      if (!isUnique(withSimpleParamTypes, i)) {
        // Distinct types can have the same simple name, as `a.X` and `b.X` do.
        withQualifiedParamTypes.set(
            i, descriptions.get(i) + parameterTypes(requiringMethods.get(i), true));
      }
    }
    List<String> withQualifiedTypes = new ArrayList<>(withQualifiedParamTypes);
    for (int i = 0; i < withQualifiedParamTypes.size(); i++) {
      if (!isUnique(withQualifiedParamTypes, i)) {
        // Distinct declaring types can have the same simple name, as `a.Callback` and
        // `b.Callback` do.
        ExecutableElement method = requiringMethods.get(i);
        withQualifiedTypes.set(i, qualifiedDescription(method) + parameterTypes(method, true));
      }
    }
    StringJoiner methods = new StringJoiner(", ", " (required by ", ")");
    methods.setEmptyValue("");
    for (int i = 0; i < withQualifiedTypes.size(); i++) {
      String description = withQualifiedTypes.get(i);
      if (!isUnique(withQualifiedTypes, i)) {
        // Distinct type variables can have the same name, as the `T` of a class and the `T` of a
        // generic method do.  The two methods' parameter types have distinct erasures, as
        // `run(Runnable)` and `run(Marker)` do, if both methods are declared by the same type.
        ExecutableElement method = requiringMethods.get(i);
        description = qualifiedDescription(method) + erasedParameterTypes(method);
      }
      methods.add(description);
    }
    return methods.toString();
  }

  /**
   * Returns the erasures of the parameter types of {@code method}, parenthesized and
   * comma-separated, with the qualified name of each class or interface, as in
   * "(java.lang.Runnable, a.Marker)".
   *
   * @param method a method or constructor
   * @return the erasures of the parameter types of {@code method}
   */
  private String erasedParameterTypes(ExecutableElement method) {
    StringJoiner result = new StringJoiner(", ", "(", ")");
    for (VariableElement param : method.getParameters()) {
      result.add(qualifiedTypeName(types.erasure(param.asType())));
    }
    return result.toString();
  }

  /**
   * Returns a description of {@code method} like {@link ElementUtils#getSimpleDescription}, but
   * with the qualified name of its declaring class or interface, as in "a.Callback.apply".
   *
   * @param method a method or constructor
   * @return a description of {@code method} that uses the qualified name of its declaring type
   */
  private static String qualifiedDescription(ExecutableElement method) {
    TypeElement enclosing = (TypeElement) method.getEnclosingElement();
    Name qualifiedTypeName = enclosing.getQualifiedName();
    if (qualifiedTypeName.isEmpty()) {
      // An anonymous class has no qualified name.
      return ElementUtils.getSimpleDescription(method).toString();
    }
    Name methodName = method.getSimpleName();
    return switch (methodName.toString()) {
      case "<init>" -> qualifiedTypeName + " constructor";
      case "<clinit>" -> "class initializer for " + qualifiedTypeName;
      default -> qualifiedTypeName + "." + methodName;
    };
  }

  /**
   * Returns true if the element of {@code strings} at {@code index} occurs nowhere else in it.
   *
   * @param strings a list of strings
   * @param index an index into {@code strings}
   * @return true if {@code strings.get(index)} occurs in {@code strings} only at {@code index}
   */
  private static boolean isUnique(List<String> strings, int index) {
    String s = strings.get(index);
    return strings.indexOf(s) == index && strings.lastIndexOf(s) == index;
  }

  /**
   * Returns the parameter types of {@code method}, parenthesized and comma-separated, as in
   * "(String, Plain)".
   *
   * @param method a method or constructor
   * @param qualified if true, use the qualified name of each class or interface; otherwise, its
   *     simple name
   * @return the parameter types of {@code method}
   */
  private static String parameterTypes(ExecutableElement method, boolean qualified) {
    StringJoiner result = new StringJoiner(", ", "(", ")");
    for (VariableElement param : method.getParameters()) {
      TypeMirror type = param.asType();
      result.add(qualified ? qualifiedTypeName(type) : TypesUtils.simpleTypeName(type));
    }
    return result.toString();
  }

  /**
   * Returns the name of a type, like {@link TypesUtils#simpleTypeName}, but with the qualified name
   * of a class or interface, as in "a.X[]".
   *
   * @param type a type
   * @return the name of {@code type}, without annotations or type arguments
   */
  private static String qualifiedTypeName(TypeMirror type) {
    return switch (type.getKind()) {
      case ARRAY -> qualifiedTypeName(((ArrayType) type).getComponentType()) + "[]";
      case DECLARED -> TypesUtils.getQualifiedName((DeclaredType) type);
      default -> TypesUtils.simpleTypeName(type);
    };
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
    // Before checkArguments, which scans the arguments.
    List<LambdaExpressionTree> recorded = recordFunctionalArguments(method, tree.getArguments());
    List<AnnotatedTypeMirror> params;
    boolean argumentsChecked = false;
    try {
      params =
          AnnotatedTypes.adaptParameters(atypeFactory, invokedMethod, tree.getArguments(), tree);
      checkArguments(params, tree.getArguments(), methodName, method.getParameters());
      argumentsChecked = true;
    } finally {
      if (!argumentsChecked) {
        discardFunctionalArgumentRequirements(recorded);
      }
    }
    finishFunctionalArgumentRequirements(recorded);
    checkVarargs(invokedMethod, tree);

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

    // An anonymous class's arguments are passed to its super constructor.  This is called before
    // checkArguments, which scans the arguments.
    List<LambdaExpressionTree> recorded =
        recordFunctionalArguments(superConstructor, passedArguments);
    boolean argumentsChecked = false;
    try {
      checkArguments(params, passedArguments, constructorName, superConstructor.getParameters());
      argumentsChecked = true;
    } finally {
      if (!argumentsChecked) {
        discardFunctionalArgumentRequirements(recorded);
      }
    }
    finishFunctionalArgumentRequirements(recorded);
    checkVarargs(constructorType, tree);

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
    checkUnconsumedFunctionalArgumentRequirements(tree);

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
   * Checks the lambda's body against the purity annotations ({@code @SideEffectFree},
   * {@code @Deterministic}, or {@code @Pure}) of each method through which a call can run the
   * lambda: the functional interface method that the lambda implements, and the other methods that
   * {@link #methodsThatRun} returns. If the lambda is passed to a functional-interface parameter,
   * also checks the body against the purity that the callee requires of it, which {@link
   * #checkFunctionalArgument} recorded.
   *
   * <p>Each error message, such as {@code purity.call}, names the methods whose annotations require
   * the purity kind that the body lacks. Such a method might be a method of a superinterface or of
   * another bound of an intersection target type, rather than the functional interface method, or
   * it might be the callee that the lambda is passed to.
   *
   * <p>Under {@code -Ainfer}, reports no error, but instead infers the purity of those methods from
   * the lambda's body.
   *
   * <p>The analogous check for a method reference is {@link
   * OverrideChecker#checkMethodReferencePurity}.
   *
   * @param tree a lambda expression
   * @param functionType the type of the functional interface method that {@code tree} implements
   */
  protected void checkLambdaPurity(
      LambdaExpressionTree tree, AnnotatedExecutableType functionType) {
    if (!checkPurityAnnotations && !infer) {
      // There is no work to do.
      return;
    }
    List<ExecutableElement> methods = methodsThatRun(tree, functionType.getElement());
    // The body must be at least as pure as each method through which a call can run it.
    Map<ExecutableElement, EnumSet<PurityKind>> requirements = purityRequirements(methods);
    // If the lambda is passed to a functional-interface parameter, the body must also have the
    // purity that the callee requires of it; see `checkFunctionalArgument`.  The callee is named
    // with the other methods in a diagnostic.
    @Nullable FunctionalArgumentRequirements argumentRequirements =
        functionalArgumentRequirements.remove(tree);
    if (argumentRequirements != null) {
      argumentRequirements
          .requirements()
          .forEach((callee, kinds) ->
              requirements.merge(callee, kinds, BaseTypeVisitor::unionOfPurityKinds));
    }
    EnumSet<PurityKind> purityKinds = EnumSet.noneOf(PurityKind.class);
    for (EnumSet<PurityKind> kinds : requirements.values()) {
      purityKinds.addAll(kinds);
    }
    // Do not report errors while inferring.  The purity annotations on `methods` may have been
    // written by inference, which has not yet taken this lambda into account; the code below does
    // that.  The annotations are checked when the inference output is type-checked.
    boolean needToCheck = checkPurityAnnotations && !infer && !purityKinds.isEmpty();

    TreePath body = new TreePath(getCurrentPath(), tree.getBody());
    if (needToCheck) {
      // `checkFunctionalArgument` checked the body with the same enclosing method and assumptions.
      PurityResult r =
          argumentRequirements != null
              ? argumentRequirements.bodyPurity()
              : PurityChecker.checkPurity(
                  body,
                  atypeFactory,
                  TreePathUtil.enclosingMethod(getCurrentPath()),
                  atypeFactory.getProcessingEnv(),
                  assumeSideEffectFree,
                  assumeDeterministic,
                  assumePureGetters);
      if (!r.isPure(purityKinds)) {
        reportLambdaPurityErrors(r, purityKinds, requirements);
      }
    }

    if (infer) {
      EnumSet<PurityKind> lambdaKinds =
          purityForInference(
                  Collections.singletonList(body), TreePathUtil.enclosingMethod(getCurrentPath()))
              .getKinds();
      inferFunctionalMethodPurity(methods, lambdaKinds, tree);
    }
  }

  /**
   * Calls {@link #checkFunctionalArguments}, and returns the lambdas for which it recorded
   * requirements. Call this before the arguments are scanned, and pass the result to {@link
   * #finishFunctionalArgumentRequirements} after they are scanned, or to {@link
   * #discardFunctionalArgumentRequirements} if scanning them throws an exception.
   *
   * @param callee the invoked method or constructor
   * @param args the arguments to {@code callee}
   * @return the lambdas for which {@link #checkFunctionalArguments} recorded requirements
   */
  private List<LambdaExpressionTree> recordFunctionalArguments(
      ExecutableElement callee, List<? extends ExpressionTree> args) {
    if (!checkPurityAnnotations || infer) {
      // `checkFunctionalArguments` records nothing.
      return Collections.emptyList();
    }
    @Nullable List<LambdaExpressionTree> oldRecorded = lambdasRecordedByInvocation;
    // An ArrayList allocates no storage until an element is added, and most invocations record
    // nothing.
    List<LambdaExpressionTree> recorded = new ArrayList<>();
    lambdasRecordedByInvocation = recorded;
    boolean succeeded = false;
    try {
      checkFunctionalArguments(callee, args);
      succeeded = true;
    } finally {
      lambdasRecordedByInvocation = oldRecorded;
      if (!succeeded) {
        discardFunctionalArgumentRequirements(recorded);
      }
    }
    return recorded;
  }

  /**
   * Checks each lambda argument for which {@link #checkFunctionalArguments} recorded a requirement,
   * during the current invocation, that the visit of the lambda did not consume, and discards the
   * requirement. That happens only if a subclass overrides {@link #visitLambdaExpression} without
   * calling {@code super}. A requirement that the visit of the lambda consumed is not checked
   * again. If the arguments were not completely checked, because checking them threw an exception,
   * call {@link #discardFunctionalArgumentRequirements} instead.
   *
   * <p>Requirements that an enclosing invocation recorded are not affected.
   *
   * @param recorded the lambdas for which requirements were recorded for the current invocation, as
   *     returned by {@link #recordFunctionalArguments}
   */
  private void finishFunctionalArgumentRequirements(List<LambdaExpressionTree> recorded) {
    try {
      for (LambdaExpressionTree lambda : recorded) {
        checkUnconsumedFunctionalArgumentRequirements(lambda);
      }
    } finally {
      // Discard every requirement, even if reporting one of them threw an exception.
      discardFunctionalArgumentRequirements(recorded);
    }
  }

  /**
   * Discards, without checking them, the requirements that {@link #checkFunctionalArguments}
   * recorded for the current invocation. Call this instead of {@link
   * #finishFunctionalArgumentRequirements} if checking the invocation's arguments threw an
   * exception, so that no requirement outlives the invocation.
   *
   * @param recorded the lambdas for which requirements were recorded for the current invocation, as
   *     returned by {@link #recordFunctionalArguments}
   */
  private void discardFunctionalArgumentRequirements(List<LambdaExpressionTree> recorded) {
    for (LambdaExpressionTree lambda : recorded) {
      functionalArgumentRequirements.remove(lambda);
    }
  }

  /**
   * Checks the body of {@code tree} against the purity that callees require of it, if {@link
   * #checkLambdaPurity} did not do so. That happens only if a subclass overrides {@link
   * #checkLambdaPurity} or {@link #visitLambdaExpression} without calling {@code super}. Each
   * callee that requires purity of the lambda, which {@link #checkFunctionalArgument} recorded, is
   * named in the diagnostic. In any case, discards what {@link #checkFunctionalArgument} recorded
   * for {@code tree}.
   *
   * @param tree a lambda expression
   */
  private void checkUnconsumedFunctionalArgumentRequirements(LambdaExpressionTree tree) {
    @Nullable FunctionalArgumentRequirements argumentRequirements =
        functionalArgumentRequirements.remove(tree);
    if (argumentRequirements == null || !checkPurityAnnotations || infer) {
      return;
    }
    EnumSet<PurityKind> purityKinds = EnumSet.noneOf(PurityKind.class);
    for (EnumSet<PurityKind> kinds : argumentRequirements.requirements().values()) {
      purityKinds.addAll(kinds);
    }
    PurityResult r = argumentRequirements.bodyPurity();
    if (!purityKinds.isEmpty() && !r.isPure(purityKinds)) {
      reportLambdaPurityErrors(r, purityKinds, argumentRequirements.requirements());
    }
  }

  /**
   * Reports errors found during purity checking of a lambda body, by calling {@link
   * #reportPurityErrors(PurityResult, EnumSet)}, as for a method body. Thus, a visitor that
   * overrides that method also customizes the reporting of purity errors in a lambda body. By
   * default, that method calls {@link #reportPurityErrors(PurityResult, EnumSet, Map)} with {@code
   * requirements}, so that each error message names the methods that require the missing purity.
   *
   * @param result the result of the purity analysis
   * @param expectedKinds the expected purity for the lambda body
   * @param requirements the methods through which a call can run the lambda and the callees that
   *     require purity of it, each with the purity kinds that it requires, which might not include
   *     every kind in {@code expectedKinds}; used for diagnostics
   */
  private void reportLambdaPurityErrors(
      PurityResult result,
      EnumSet<PurityKind> expectedKinds,
      Map<ExecutableElement, EnumSet<PurityKind>> requirements) {
    Map<ExecutableElement, EnumSet<PurityKind>> oldRequirements = lambdaPurityRequirements;
    lambdaPurityRequirements = requirements;
    try {
      reportPurityErrors(result, expectedKinds);
    } finally {
      lambdaPurityRequirements = oldRequirements;
    }
  }

  /**
   * Returns the purity kinds of each of the given methods, for naming in a purity error message the
   * methods that require a purity kind.
   *
   * @param methods methods through which a call can run a lambda; see {@link #methodsThatRun}
   * @return the purity kinds of each method, in the order of {@code methods}
   */
  private Map<ExecutableElement, EnumSet<PurityKind>> purityRequirements(
      List<ExecutableElement> methods) {
    Map<ExecutableElement, EnumSet<PurityKind>> result = new LinkedHashMap<>();
    for (ExecutableElement method : methods) {
      result.put(method, PurityUtils.getPurityKinds(atypeFactory, method));
    }
    return result;
  }

  /**
   * Returns the union of two sets of purity kinds, without side-effecting either of them.
   *
   * @param kinds1 a set of purity kinds
   * @param kinds2 a set of purity kinds
   * @return the union of {@code kinds1} and {@code kinds2}
   */
  private static EnumSet<PurityKind> unionOfPurityKinds(
      EnumSet<PurityKind> kinds1, EnumSet<PurityKind> kinds2) {
    EnumSet<PurityKind> result = EnumSet.copyOf(kinds1);
    result.addAll(kinds2);
    return result;
  }

  /**
   * Records in whole-program inference the purity of each of the given methods, as constrained by
   * the given lambda or method reference, which a call through any of the methods can run.
   * Whole-program inference lubs the recorded purity with the purity that it already has for each
   * method. The lambda or method reference constrains each method's purity just as an overriding
   * method does; see the treatment of overridden methods in {@link #checkPurityAnnotations}.
   * Nothing is recorded for a method whose body this visitor skips (see {@link #isBodySkipped}).
   *
   * @param methods the methods through which a call can run {@code tree}, as {@link
   *     #methodsThatRun} returns them
   * @param implementationKinds the purity kinds of {@code tree}
   * @param tree a lambda, a method reference, or the declaration of a class that inherits an
   *     implementation of the methods; used for diagnostics
   */
  private void inferFunctionalMethodPurity(
      List<ExecutableElement> methods, EnumSet<PurityKind> implementationKinds, Tree tree) {
    WholeProgramInference wpi = atypeFactory.getWholeProgramInference();
    if (wpi == null) {
      throw new BugInCF("No WPI while inferring purity of " + tree);
    }
    // Compute the override relationships among `methods` once, rather than once per method.
    Map<ExecutableElement, List<ExecutableElement>> inheritors = inheritorsAmong(methods);
    for (ExecutableElement method : methods) {
      if (isBodySkipped(method)) {
        // Inference lubs the purity of `tree` with that of the method's body, but the body is not
        // analyzed.  Inferring from `tree` alone could make the method purer than its body.  The
        // checks of `tree` against the method are unaffected.
        continue;
      }
      EnumSet<PurityKind> kinds = EnumSet.copyOf(implementationKinds);
      if (method.getReturnType().getKind() == TypeKind.VOID) {
        kinds.remove(PurityKind.DETERMINISTIC);
      }
      // Do not infer a kind that would newly constrain the arguments at call sites.  The methods
      // have different parameters, so the kinds that are safe to infer depend on the method.
      inferPurityAnno(
          kindsSafeToInferWithInheritors(
              method, kinds, inheritors.getOrDefault(method, Collections.emptyList())),
          wpi,
          method);
    }
  }

  /**
   * Returns true if {@code method} has a body in source code that this visitor does not analyze,
   * because of {@code -AskipDefs}, {@code -AonlyDefs}, {@code -AskipFiles}, or {@link
   * #shouldSkipClass}.
   *
   * @param method a method
   * @return true if {@code method} has a body in source code that this visitor skips
   */
  private boolean isBodySkipped(ExecutableElement method) {
    if (method.getModifiers().contains(Modifier.ABSTRACT)) {
      return false;
    }
    MethodTree methodTree = trees.getTree(method);
    if (methodTree == null) {
      // The method is not in source code.
      return false;
    }
    if (checker.shouldSkipDefs(methodTree)) {
      return true;
    }
    // A class that `visitClass` skips is skipped with every class nested in it.
    for (Element enclosing = method.getEnclosingElement();
        enclosing != null;
        enclosing = enclosing.getEnclosingElement()) {
      if (enclosing instanceof TypeElement enclosingType) {
        ClassTree classTree = trees.getTree(enclosingType);
        if (classTree != null
            && (checker.shouldSkipDefs(classTree)
                || checker.shouldSkipFiles(classTree)
                || shouldSkipClass(classTree))) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns a map from each of {@code methods} to the other elements of {@code methods} that
   * override it. A method that no other element of {@code methods} overrides is not a key.
   *
   * @param methods methods
   * @return a map from each method in {@code methods} to the other methods in {@code methods} that
   *     override it
   */
  private Map<ExecutableElement, List<ExecutableElement>> inheritorsAmong(
      List<ExecutableElement> methods) {
    Set<ExecutableElement> methodSet = new HashSet<>(methods);
    Map<ExecutableElement, List<ExecutableElement>> result = new HashMap<>();
    for (ExecutableElement other : methods) {
      for (ExecutableElement overridden : ElementUtils.getOverriddenMethods(other, types)) {
        if (!overridden.equals(other) && methodSet.contains(overridden)) {
          List<ExecutableElement> overriders =
              result.computeIfAbsent(overridden, k -> new ArrayList<>());
          if (!overriders.contains(other)) {
            overriders.add(other);
          }
        }
      }
    }
    return result;
  }

  /**
   * Returns the purity kinds that whole-program inference can infer for {@code method}, as {@link
   * #kindsSafeToInfer} does, but also accounting for each of {@code inheritors}, which override
   * {@code method}. Such a method inherits {@code method}'s purity annotations, so a kind inferred
   * for {@code method} must not newly constrain the arguments at calls to it either.
   *
   * <p>Other overriders of {@code method}, which might not even be in the program being analyzed,
   * inherit the inferred kinds too. Such an overrider has the same parameter types as {@code
   * method}, except that a parameter whose type is a type variable of {@code method}'s class can
   * have a functional-interface type in the overrider, as {@code int run(Callback f)} overrides
   * {@code int run(T f)} of {@code Parent<T>}, and a parameter whose type is a type variable of
   * {@code method} with an intersection bound can have the erasure of that bound in the overrider.
   * A call to that overrider would newly require purity of its argument. So, for a {@code method}
   * that has a parameter of the former kind, the result is just the written kinds of {@code
   * method}. For a parameter of the latter kind, the result omits only the kinds that a call to the
   * overrider would newly require of its argument, given the purity of the functional method of the
   * erasure. For example, if {@code Callback.get} is {@code @Pure}, then a call to {@code int
   * run(Callback f)} requires nothing new of its argument even if {@code run} is {@code @Pure}.
   *
   * @param method a method
   * @param kinds the purity kinds that might be inferred for {@code method}
   * @param inheritors the methods, among those through which a call can run a given lambda or
   *     method reference, that override {@code method}
   * @return the written kinds of {@code method}, plus the subset of {@code kinds} that calls to
   *     {@code method} and to its overriders would not newly require of arguments
   */
  private EnumSet<PurityKind> kindsSafeToInferWithInheritors(
      ExecutableElement method, EnumSet<PurityKind> kinds, List<ExecutableElement> inheritors) {
    if (mightHaveFunctionalParameterInOverrider(method)) {
      return writtenPurityKinds(method);
    }
    List<ExecutableElement> erasedBoundFunctions = erasedBoundFunctionalMethods(method);
    EnumSet<PurityKind> result = kindsSafeToInfer(method, kinds, erasedBoundFunctions);
    if (inheritors.isEmpty()) {
      return result;
    }
    // A kind written on `method` is inherited already, so it constrains no call newly.
    EnumSet<PurityKind> written = writtenPurityKinds(method);
    // Discarding a kind can make another one newly required (see `kindsSafeToInfer`), so repeat
    // until no method's filter discards anything.  `result` never grows, so this terminates.
    while (true) {
      EnumSet<PurityKind> unsafe = EnumSet.noneOf(PurityKind.class);
      for (ExecutableElement inheritor : inheritors) {
        EnumSet<PurityKind> unsafeForInheritor = EnumSet.copyOf(result);
        unsafeForInheritor.removeAll(kindsSafeToInfer(inheritor, result));
        unsafe.addAll(unsafeForInheritor);
      }
      unsafe.removeAll(written);
      if (unsafe.isEmpty()) {
        return result;
      }
      result.removeAll(unsafe);
      result = kindsSafeToInfer(method, result, erasedBoundFunctions);
    }
  }

  /**
   * Returns true if an override of {@code method} might have a functional-interface parameter, or a
   * parameter with a different functional method, where {@code method} has a parameter whose type
   * depends on a type variable of {@code method}'s class. Such a parameter's type is a type
   * variable of the class, or a type variable of {@code method} whose upper bound is, directly or
   * through other type variables, a type variable of the class. A type variable of the class whose
   * effective upper bound is a class other than {@code Object}, as {@code T} in {@code interface
   * Sink<T extends Number>}, in {@code T extends String}, or in {@code T extends Number &
   * Runnable}, does not count, because no override can replace it by a type that holds code (see
   * {@link #isBoundedByProperClass}): an overrider can specialize it only to a subclass, which is
   * not a functional interface. Nor does a type variable of the class whose bound is a sealed
   * interface whose permitted subtypes are final classes, as in {@code T extends Closed} where
   * {@code sealed interface Closed permits Only} and {@code final class Only implements Closed}
   * (see {@link #hasClosedSealedBound}). An overrider's other parameter types are the same as
   * {@code method}'s, or are the erasures of intersection bounds; see {@link
   * #erasedBoundFunctionalMethods}.
   *
   * @param method a method
   * @return true if {@code method} can be overridden and has a parameter whose type is, or is
   *     bounded by, a type variable of its class that an overrider can specialize to a functional
   *     interface type
   */
  private boolean mightHaveFunctionalParameterInOverrider(ExecutableElement method) {
    if (!isOverridable(method)) {
      return false;
    }
    for (VariableElement param : method.getParameters()) {
      TypeMirror type = param.asType();
      while (type instanceof TypeVariable typeVar) {
        if (!(typeVar.asElement().getEnclosingElement() instanceof ExecutableElement)
            && !isBoundedByProperClass(typeVar)
            && !hasClosedSealedBound(typeVar)) {
          // A type variable of a class.  An override can replace it by any type within its bound,
          // which might be a type that holds code.
          return true;
        }
        type = typeVar.getUpperBound();
      }
    }
    return false;
  }

  /**
   * Returns the functional methods of the parameters that an overrider of {@code method} can have
   * in place of parameters of {@code method} whose types are type variables of {@code method} with
   * intersection bounds. Such a parameter's type is a type variable of {@code method} whose upper
   * bound is, directly or through other type variables, an intersection type whose erasure is a
   * functional-interface type that holds code (see {@link PurityChecker#functionalMethodOfType}),
   * as in {@code <T extends Callback & Extra> int run(T f)}: an overrider can take the erasure of
   * the bound, as in {@code int run(Callback f)}, whose functional method is {@code Callback}'s. An
   * intersection type whose erasure is a class, as in {@code <T extends Number & Comparable<T>> int
   * put(T n)}, contributes nothing, because an overrider's parameter of type {@code Number} does
   * not hold code.
   *
   * @param method a method
   * @return the functional methods of the erasures of the intersection bounds of the parameter
   *     types of {@code method}, or an empty list if {@code method} cannot be overridden
   */
  private List<ExecutableElement> erasedBoundFunctionalMethods(ExecutableElement method) {
    if (!isOverridable(method)) {
      return Collections.emptyList();
    }
    List<ExecutableElement> result = new ArrayList<>();
    for (VariableElement param : method.getParameters()) {
      TypeMirror type = param.asType();
      while (type instanceof TypeVariable typeVar) {
        type = typeVar.getUpperBound();
      }
      if (type.getKind() == TypeKind.INTERSECTION) {
        ExecutableElement function =
            PurityChecker.functionalMethodOfType(
                types.erasure(type), atypeFactory.getProcessingEnv());
        if (function != null && !result.contains(function)) {
          result.add(function);
        }
      }
    }
    return result;
  }

  /**
   * Returns true if the effective upper bound of {@code typeVar} is a class other than {@code
   * Object}, as in {@code T extends Number} or {@code T extends Number & Runnable}, possibly
   * through other type variables or as the first component of an intersection. Every subtype of
   * such a bound is a class type, a type variable, or an intersection with a class component, none
   * of which is a functional interface type, so an overrider that specializes {@code typeVar}
   * cannot have a functional-interface parameter in its place. An unbounded type variable, or one
   * bounded by an interface, does not count: an override can replace it by a functional interface
   * type, such as {@code Runnable}.
   *
   * @param typeVar a type variable
   * @return true if the erasure of {@code typeVar} is a class other than {@code Object}
   */
  private boolean isBoundedByProperClass(TypeVariable typeVar) {
    TypeMirror erasure = types.erasure(typeVar);
    return erasure instanceof DeclaredType declaredErasure
        && !declaredErasure.asElement().getKind().isInterface()
        && !TypesUtils.isObject(erasure);
  }

  /**
   * Returns true if the erasure of the upper bound of {@code typeVar}, after following any type
   * variables, is a sealed interface whose permitted subtypes are all final classes or, in turn,
   * such sealed interfaces, as for {@code T extends Closed} where {@code sealed interface Closed
   * permits Only} and {@code final class Only implements Closed}. Then {@code typeVar} can stand
   * only for such a type. None of them is a functional interface: a sealed interface is not one
   * (JLS 9.8), and neither is a class. So an overrider that specializes {@code typeVar} cannot have
   * a functional-interface parameter in its place.
   *
   * @param typeVar a type variable
   * @return true if the erasure of the upper bound of {@code typeVar} is a sealed interface whose
   *     permitted subtypes are all final classes or such sealed interfaces
   */
  private boolean hasClosedSealedBound(TypeVariable typeVar) {
    TypeMirror bound = typeVar.getUpperBound();
    while (bound instanceof TypeVariable boundVar) {
      bound = boundVar.getUpperBound();
    }
    // The erasure of an intersection type is its first bound.  Every type that the type variable
    // can stand for is a subtype of it.
    TypeMirror erasure = types.erasure(bound);
    if (erasure.getKind() != TypeKind.DECLARED) {
      return false;
    }
    return isClosedSealedInterface(
        (TypeElement) ((DeclaredType) erasure).asElement(), new HashSet<>());
  }

  /**
   * Returns true if {@code type} is a sealed interface whose permitted subtypes are all final
   * classes or, in turn, such sealed interfaces.
   *
   * @param type a class or interface
   * @param visited the sealed interfaces that the current traversal has reached; side-effected by
   *     this method. It prevents examining a type once per path to it, which could take exponential
   *     time because a type can be a permitted subtype of multiple interfaces.
   * @return true if {@code type} is a sealed interface whose permitted subtypes are all final
   *     classes or such sealed interfaces, or if {@code type} is in {@code visited}. In the latter
   *     case, true is safe because the whole traversal fails as soon as any type in it does.
   */
  private static boolean isClosedSealedInterface(TypeElement type, Set<TypeElement> visited) {
    if (!type.getKind().isInterface() || !type.getModifiers().contains(Modifier.SEALED)) {
      return false;
    }
    if (!visited.add(type)) {
      return true;
    }
    for (TypeMirror permitted : type.getPermittedSubclasses()) {
      TypeElement subtype = (TypeElement) ((DeclaredType) permitted).asElement();
      boolean isFinalClass =
          subtype.getKind().isClass() && subtype.getModifiers().contains(Modifier.FINAL);
      if (!isFinalClass && !isClosedSealedInterface(subtype, visited)) {
        return false;
      }
    }
    return true;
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
   * Records in whole-program inference the purity of each method through which a call can run the
   * given method reference (see {@link #methodsThatRun}), as constrained by the purity annotations
   * of the referenced method and, if the method reference's qualifier is an effectively final
   * functional-interface parameter of the enclosing method, by the purity that the caller of that
   * method was required to check. This is the analogue, for a method reference, of the inference
   * that {@link #checkLambdaPurity} performs for a lambda.
   *
   * <p>If a call through one of those methods might not guarantee a purity kind that the referenced
   * method's body assumes of its functional-interface arguments, then the referenced method's
   * purity of that kind does not hold for such a call, so it is treated as lacking that kind.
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
    EnumSet<PurityKind> referencedKinds = referencedMethodPurityKinds(tree);
    // `f::get`, where `f` is an effectively final functional-interface parameter of the enclosing
    // method, denotes code that the caller of that method was required to check, as in
    // `implementationPurityKinds`.  The guarantee is empty for any other qualifier, such as a local
    // variable.
    referencedKinds.addAll(
        PurityChecker.functionalParameterCallPurity(
            atypeFactory,
            tree.getQualifierExpression(),
            TreeUtils.elementFromUse(tree),
            TreePathUtil.enclosingMethod(getCurrentPath()),
            atypeFactory.getProcessingEnv()));
    List<CallableDeclaration> declarations = callableDeclarationsThatRun(tree, functionalMethod);
    // The referenced method's purity holds only for arguments that have the purity that its body
    // assumes of them.  If a call through one of the methods does not guarantee that, then the
    // referenced method's purity of each kind that the call does not guarantee says nothing about
    // the call.  `kindsSafeToInfer` does not account for this, because the corresponding parameter
    // of such a method need not be a functional-interface parameter:  its type might be a type
    // variable, for example.
    referencedKinds.removeAll(checkMethodReferenceFunctionalParameters(tree, declarations, null));
    inferFunctionalMethodPurity(
        declarations.stream().map(CallableDeclaration::declaration).toList(),
        referencedKinds,
        tree);
  }

  /**
   * Returns the methods through which a call can run the given lambda or method reference: the
   * functional interface method that it implements, and every other method of the functional
   * interface or of its supertypes that is override-equivalent to that method in the functional
   * interface (JLS 8.4.2). The latter include each method that the functional interface method
   * overrides, and each abstract method that the functional interface inherits from another
   * superinterface, as {@code A.run} and {@code B.run} in {@code interface C extends A, B}.
   *
   * <p>If the target of the lambda or method reference is an intersection type, as in {@code (A &
   * B) C::m} or as for an argument whose parameter type is {@code T} where {@code <T extends A &
   * B>}, the result also includes each method of every bound and of its supertypes that is
   * override-equivalent to the functional interface method as a member of that bound, as javac
   * grounds it. The object that the lambda or method reference evaluates to has every bound's type,
   * so a call through any of those methods can run it. Likewise, for a target that is a
   * parameterized type, the result includes each method that is override-equivalent to the
   * functional interface method as a member of the ground target type, as {@code DefaultRun.run}
   * for a target {@code StringRun<String>}, where {@code interface DefaultRun<T> { default void
   * run(T x) {} }} and {@code interface StringRun<T> extends DefaultRun<T> { void run(String x);
   * }}.
   *
   * <p>The result contains no method of {@code Object}. A public method of {@code Object} is never
   * a functional interface method (JLS 9.8), and code outside {@code java.lang} cannot call a
   * protected method of {@code Object}, such as {@code clone}, on the object that a lambda or a
   * method reference evaluates to.
   *
   * @param tree a lambda or a method reference
   * @param functionalMethod the functional interface method that {@code tree} implements
   * @return the methods through which a call can run {@code tree}, starting with {@code
   *     functionalMethod}
   * @see #callableDeclarationsThatRun
   */
  List<ExecutableElement> methodsThatRun(Tree tree, ExecutableElement functionalMethod) {
    return callableDeclarationsThatRun(tree, functionalMethod).stream()
        .map(CallableDeclaration::declaration)
        .toList();
  }

  /**
   * Returns the methods that {@link #methodsThatRun} returns, each together with the type through
   * which a call to it can run the given lambda or method reference: the type that declares or
   * inherits the functional interface method, or, for a method of another bound of an intersection
   * cast, that bound.
   *
   * @param tree a lambda or a method reference
   * @param functionalMethod the functional interface method that {@code tree} implements
   * @return the methods through which a call can run {@code tree}, starting with {@code
   *     functionalMethod}, each with the type through which such a call is made
   */
  List<CallableDeclaration> callableDeclarationsThatRun(
      Tree tree, ExecutableElement functionalMethod) {
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    List<DeclaredType> targetBounds = intersectionTargetBounds(tree);
    TypeElement owner = (TypeElement) functionalMethod.getEnclosingElement();
    TypeMirror erasedOwner = types.erasure(owner.asType());
    // The type that the functional method is a member of.  For an intersection target, it is one of
    // the ground bounds.
    DeclaredType targetType = null;
    for (DeclaredType bound : targetBounds) {
      if (types.isSubtype(types.erasure(bound), erasedOwner)) {
        targetType = bound;
        break;
      }
    }
    // The ground target types, as javac attributes them, through whose members the methods that
    // can run `tree` are found:  the bounds of an intersection target, or else the target type.
    List<DeclaredType> groundTargets = targetBounds;
    if (targetType == null) {
      TypeMirror treeType = TreeUtils.typeOf(tree);
      if (treeType instanceof DeclaredType declaredTreeType
          && types.isSubtype(types.erasure(declaredTreeType), erasedOwner)) {
        targetType = declaredTreeType;
        if (declaredTreeType.getTypeArguments().stream()
            .noneMatch(arg -> arg.getKind() == TypeKind.WILDCARD)) {
          groundTargets = Collections.singletonList(declaredTreeType);
        }
      } else {
        targetType = (DeclaredType) owner.asType();
      }
    }

    List<CallableDeclaration> result = new ArrayList<>();
    // The declarations in `result`, for fast membership tests.
    Set<ExecutableElement> found = new HashSet<>();
    result.add(new CallableDeclaration(functionalMethod, targetType));
    found.add(functionalMethod);
    TypeElement functionalInterface = (TypeElement) targetType.asElement();
    // Use the functional interface's declared type, whose type arguments are its own type
    // variables, so that a wildcard in the type of `tree` does not matter.
    DeclaredType interfaceType = (DeclaredType) functionalInterface.asType();
    ExecutableType functionalMethodType =
        (ExecutableType) types.asMemberOf(interfaceType, functionalMethod);
    for (TypeElement supertype : ElementUtils.getAllSupertypes(functionalInterface, env)) {
      if (TypesUtils.isObject(supertype.asType())) {
        continue;
      }
      for (ExecutableElement method : ElementFilter.methodsIn(supertype.getEnclosedElements())) {
        if (!method.equals(functionalMethod)
            && isOverrideEquivalent(method, interfaceType, functionalMethod, functionalMethodType)
            && found.add(method)) {
          result.add(new CallableDeclaration(method, targetType));
        }
      }
    }

    if (!groundTargets.isEmpty()) {
      // The ground targets' type arguments are the ones that javac grounded, so compare against
      // the functional method as a member of the target type, whose type arguments are also
      // grounded by javac.  The target type is one of `groundTargets`, because one of them
      // declares or inherits the functional method.
      ExecutableType targetMethodType =
          (ExecutableType) types.asMemberOf(targetType, functionalMethod);
      // A supertype that the loop above visited is visited again, because one of its methods
      // might match only as a member of a ground target.  For example, given `interface X<T> {
      // default void run(T x) {} }` and `interface Y<T> extends X<T> { void run(String x); }`, a
      // lambda whose target is `Y<String>` or `Y<String> & Serializable` implements `Y.run`, and
      // `X.run` matches it as a member of `Y<String>` but not as a member of `Y<T>`.
      Set<TypeElement> visited = new HashSet<>();
      for (DeclaredType bound : groundTargets) {
        for (TypeElement supertype :
            ElementUtils.getAllSupertypes((TypeElement) bound.asElement(), env)) {
          if (!visited.add(supertype) || TypesUtils.isObject(supertype.asType())) {
            continue;
          }
          for (ExecutableElement method :
              ElementFilter.methodsIn(supertype.getEnclosedElements())) {
            if (!found.contains(method)
                && isOverrideEquivalent(method, bound, functionalMethod, targetMethodType)) {
              found.add(method);
              result.add(new CallableDeclaration(method, bound));
            }
          }
        }
      }
    }
    return result;
  }

  /**
   * Returns true if {@code method}, as a member of {@code type}, is an instance method that is
   * override-equivalent to {@code functionalMethod}, whose type is {@code functionalMethodType}
   * (JLS 8.4.2).
   *
   * @param method a method of {@code type} or of one of its supertypes
   * @param type a type
   * @param functionalMethod a functional interface method
   * @param functionalMethodType the type of {@code functionalMethod}, as a member of a subtype or a
   *     supertype of {@code type}
   * @return true if {@code method} is override-equivalent to {@code functionalMethod}
   */
  private boolean isOverrideEquivalent(
      ExecutableElement method,
      DeclaredType type,
      ExecutableElement functionalMethod,
      ExecutableType functionalMethodType) {
    if (!method.getSimpleName().contentEquals(functionalMethod.getSimpleName())
        || method.getModifiers().contains(Modifier.STATIC)
        || method.getModifiers().contains(Modifier.PRIVATE)) {
      return false;
    }
    ExecutableType methodType = (ExecutableType) types.asMemberOf(type, method);
    return types.isSubsignature(functionalMethodType, methodType)
        || types.isSubsignature(methodType, functionalMethodType);
  }

  /**
   * If the target of the given lambda or method reference is an intersection type, returns the
   * bounds of that type that are class or interface types. Otherwise, returns an empty list.
   *
   * <p>The target is an intersection type if the lambda or method reference is cast to one, or if
   * it is an argument whose inferred target is one, as for a parameter of type {@code T} where
   * {@code <T extends A & B>}.
   *
   * <p>The bounds are those of javac's type for the lambda or method reference, not those of the
   * written type. They are ground (JLS 9.9, 15.27.3): javac instantiates each bound with the
   * parameter types of an explicitly typed lambda (JLS 18.5.3) and replaces it by a
   * parameterization without wildcards. For example, the bound {@code Open<? super Callback>}
   * becomes {@code Open<Callback>}, or {@code Open<Object>} if the lambda's parameter is declared
   * as {@code Object}. These are the bounds that javac uses when it determines which methods the
   * lambda or method reference implements.
   *
   * @param tree a lambda or a method reference
   * @return the ground bounds, as javac attributes them, of the intersection type that is the
   *     target of {@code tree}, or an empty list
   */
  private List<DeclaredType> intersectionTargetBounds(Tree tree) {
    if (!(TreeUtils.typeOf(tree) instanceof IntersectionType intersection)) {
      return Collections.emptyList();
    }
    List<DeclaredType> result = new ArrayList<>();
    for (TypeMirror bound : intersection.getBounds()) {
      if (bound.getKind() == TypeKind.DECLARED) {
        result.add((DeclaredType) bound);
      }
    }
    return result;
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
    // wildcard type arguments is a captured type variable.
    AnnotatedTypeMirror castExpressionType = atypeFactory.getAnnotatedType(typeCastTree);
    if (castExpressionType.getKind() != TypeKind.DECLARED) {
      return castExpressionType;
    }
    // The type of the type tree has the type arguments as written.  Its primary annotations might
    // differ, because tree annotators such as PropagationTreeAnnotator set the primary
    // annotations of the cast expression.  Copy them exactly, rather than calling
    // `replaceAnnotations`, which keeps only one of two conflicting annotations such as `@Tainted
    // @Untainted`; validateTypeOf must see both in order to report `conflicting.annos`.
    AnnotatedTypeMirror uncapturedCastType =
        atypeFactory.getAnnotatedTypeFromTypeTree(typeCastTree.getType());
    uncapturedCastType.clearPrimaryAnnotations();
    uncapturedCastType.addAnnotations(castExpressionType.getPrimaryAnnotations());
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
   *       not a subtype of {@code Collection<@NonNull String>}.
   *   <li>Every unchecked type argument of {@code castType} contains every type that its type
   *       parameter permits; see {@link #uncheckedTypeArgumentsContainAllPermittedTypes}.
   * </ul>
   *
   * <p>The primary qualifiers of an expression bound whose Java type is unrelated to that of {@code
   * castType} (as in a cast between two unrelated interfaces) are not compared.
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
    boolean isUncheckedFromEveryBound = true;
    for (AnnotatedTypeMirror exprBound : exprBounds) {
      if (!TypesUtils.isUncheckedCast(
          exprBound.getUnderlyingType(), castTM, atypeFactory.getProcessingEnv())) {
        isUncheckedFromEveryBound = false;
        break;
      }
    }
    if (isUncheckedFromEveryBound) {
      return false;
    }
    for (AnnotatedTypeMirror exprBound : exprBounds) {
      TypeMirror exprBoundTM = exprBound.getUnderlyingType();
      if (types.isSubtype(exprBoundTM, castTM)) {
        if (!typeHierarchy.isSubtype(exprBound, castType)) {
          return false;
        }
      } else if (TypesUtils.isErasedSubtype(castTM, exprBoundTM, types)) {
        // TypeHierarchy#isSubtype requires the Java type of its first argument to be a subtype of
        // the Java type of its second argument, so compare exprBound to the supertype of castType
        // that has the same erasure as exprBound.
        AnnotatedTypeMirror castTypeAsExprBound =
            AnnotatedTypes.castedAsSuper(atypeFactory, castType, exprBound);
        if (!typeHierarchy.isSubtype(exprBound, castTypeAsExprBound)) {
          return false;
        }
      }
    }
    return uncheckedTypeArgumentsContainAllPermittedTypes(castType, exprType.getUnderlyingType());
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
   * qualifier. The bounds of type variables are not searched.
   *
   * @param type an annotated type, such as a supertype of a generic class
   * @param typeParameter a type parameter of the generic class
   * @return true if {@code type} contains an occurrence of {@code typeParameter} that preserves the
   *     qualifiers of its type argument
   */
  private boolean containsQualifierPreservingOccurrence(
      AnnotatedTypeMirror type, AnnotatedTypeVariable typeParameter) {
    return containsQualifierPreservingOccurrence(
        type, typeParameter, Collections.newSetFromMap(new IdentityHashMap<>()));
  }

  /**
   * Implements {@link #containsQualifierPreservingOccurrence(AnnotatedTypeMirror,
   * AnnotatedTypeVariable)}. A type can be cyclic: for example, the type argument of the raw type
   * {@code Raw}, where {@code class Raw<T extends Raw>}, is a wildcard whose bound is {@code Raw}
   * again. So this method does not search a type that it has already searched or is searching. The
   * result for such a type is false, because the search that visited the type first finds any
   * occurrence within it.
   *
   * @param type an annotated type, such as a supertype of a generic class
   * @param typeParameter a type parameter of the generic class
   * @param visited the types that have been searched or are being searched, compared by reference
   *     equality
   * @return true if {@code type} contains an occurrence of {@code typeParameter} that preserves the
   *     qualifiers of its type argument
   */
  private boolean containsQualifierPreservingOccurrence(
      AnnotatedTypeMirror type,
      AnnotatedTypeVariable typeParameter,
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
        if (enclosingType != null
            && containsQualifierPreservingOccurrence(enclosingType, typeParameter, visited)) {
          return true;
        }
        for (AnnotatedTypeMirror typeArg : declaredType.getTypeArguments()) {
          if (containsQualifierPreservingOccurrence(typeArg, typeParameter, visited)) {
            return true;
          }
        }
        return false;
      }
      case ARRAY -> {
        return containsQualifierPreservingOccurrence(
            ((AnnotatedArrayType) type).getComponentType(), typeParameter, visited);
      }
      case WILDCARD -> {
        AnnotatedWildcardType wildcard = (AnnotatedWildcardType) type;
        return containsQualifierPreservingOccurrence(
                wildcard.getExtendsBound(), typeParameter, visited)
            || containsQualifierPreservingOccurrence(
                wildcard.getSuperBound(), typeParameter, visited);
      }
      default -> {
        return false;
      }
    }
  }

  /**
   * Returns true if every unchecked type argument of {@code castType} contains (JLS 4.5.1) every
   * type that its type parameter permits. Only a wildcard can: its upper bound must be a supertype
   * of the type parameter's upper bound, and its lower bound must be a subtype of the type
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
   * </ul>
   *
   * <p>In the last case, the type parameter must appear in the supertype without an annotation that
   * overwrites the qualifier of its type argument. For example, if {@code B<T>} extends {@code
   * Shared<@Nullable T>}, then {@code Shared<@Nullable T>} does not determine the qualifier of the
   * type argument of {@code B}, so in a cast from {@code Shared<@Nullable String>} to {@code
   * B<@NonNull String>}, the type argument of {@code B} is unchecked.
   *
   * <p>For example, a cast from {@code Object} or from a raw {@code List} to {@code List<?
   * extends @NonNull Object>} is unsafe. A cast from the null type has no unchecked type argument.
   *
   * <p>If {@code castType} or an array component of {@code castType} is an array that corresponds
   * to a non-array in {@code exprTM}, then {@code exprTM} determines nothing about the components
   * of that array. For example, {@code String[]} corresponds to {@code Object} in a cast from
   * {@code Object} to {@code String[]}, and the {@code String[]} component corresponds to {@code
   * Object} in a cast from {@code Object[]} to {@code String[][]}; in each, {@code exprTM}
   * determines nothing about the {@code String} elements. The qualifiers of those components must
   * permit every value of their type.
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
        for (AnnotationMirror bound :
            atypeFactory.getTypeDeclarationBounds(castComponent.getUnderlyingType())) {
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
    // The supertypes of genericCastType that have the same erasure as a non-raw bound of exprTM,
    // such as Collection<E>.
    List<Type> genericCastTypeAsExprBounds = new ArrayList<>(exprBoundTMs.size());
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
        // so every type argument is checked.  isCastSafeIncludingElementTypes compared them.
        return true;
      }
      Type genericCastTypeAsExprBound =
          (Type)
              TypesUtils.asSuper(
                  genericCastType, types.erasure(exprBoundTM), atypeFactory.getProcessingEnv());
      if (genericCastTypeAsExprBound != null) {
        genericCastTypeAsExprBounds.add(genericCastTypeAsExprBound);
      }
    }
    // The generic class of castType, with the declared bounds of its type parameters.
    AnnotatedDeclaredType annotatedGenericCastType = atypeFactory.getAnnotatedType(castElement);
    // The annotated versions of genericCastTypeAsExprBounds, as supertypes of
    // annotatedGenericCastType.
    List<AnnotatedDeclaredType> annotatedGenericCastTypeAsExprBounds =
        new ArrayList<>(genericCastTypeAsExprBounds.size());
    for (Type genericCastTypeAsExprBound : genericCastTypeAsExprBounds) {
      annotatedGenericCastTypeAsExprBounds.add(
          AnnotatedTypes.asSuper(
              atypeFactory,
              annotatedGenericCastType,
              atypeFactory.getAnnotatedType((TypeElement) genericCastTypeAsExprBound.asElement())));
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
        if (annotatedGenericCastTypeAsExprBounds.stream()
            .anyMatch(t -> containsQualifierPreservingOccurrence(t, typeParameter))) {
          // The type parameter appears, without an annotation that overwrites the qualifier of
          // its type argument, in some element of annotatedGenericCastTypeAsExprBounds.  So this
          // type argument is checked; isCastSafeIncludingElementTypes compared it with that bound.
          continue;
        }
        // The run-time check of a cast verifies only the class of the value, so in place of an
        // unchecked type argument, the value can have any type argument within the bounds of
        // its type parameter.  The type argument of castType must contain all of them.
        AnnotatedTypeMirror typeArg = typeArgs.get(i);
        if (typeArg.getKind() != TypeKind.WILDCARD) {
          // Only a wildcard can contain every type within the bounds of a type parameter.
          return false;
        }
        AnnotatedWildcardType wildcard = (AnnotatedWildcardType) typeArg;
        if (!typeHierarchy.isSubtype(typeParameter.getUpperBound(), wildcard.getExtendsBound())
            || !typeHierarchy.isSubtype(wildcard.getSuperBound(), typeParameter.getLowerBound())) {
          return false;
        }
      }
    }
    return true;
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
    if (!isTypeCastSafe(castType, exprType)) {
      return false;
    }

    if (atypeFactory.hasQualifierParameterInHierarchy(exprType, top)) {
      // The isTypeCastSafe call above checked that the exprType is a subtype of castType,
      // so just check the reverse to check that the qualifiers are equivalent.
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
    if (valueExpTree instanceof MemberReferenceTree
        || valueExpTree instanceof LambdaExpressionTree) {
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

    if (functionalInterface.getKind() == TypeKind.INTERSECTION) {
      // The target is an inferred intersection type, as for an argument whose parameter type is
      // `T` where `<T extends A & B>`.  As for an intersection cast, use the bound that declares or
      // inherits the functional method.
      TypeMirror erasedFnOwner =
          types.erasure(functionType.getElement().getEnclosingElement().asType());
      for (AnnotatedTypeMirror bound :
          ((AnnotatedIntersectionType) functionalInterface).getBounds()) {
        if (types.isSubtype(types.erasure(bound.getUnderlyingType()), erasedFnOwner)) {
          functionalInterface = bound;
          break;
        }
      }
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
