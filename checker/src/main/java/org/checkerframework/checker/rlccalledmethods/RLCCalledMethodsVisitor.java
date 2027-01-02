package org.checkerframework.checker.rlccalledmethods;

import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Symbol.MethodSymbol;
import com.sun.tools.javac.code.Symbol.TypeSymbol;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.calledmethods.CalledMethodsVisitor;
import org.checkerframework.checker.calledmethods.EnsuresCalledMethodOnExceptionContract;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.mustcall.CreatesMustCallForToJavaExpression;
import org.checkerframework.checker.mustcall.MustCallAnnotatedTypeFactory;
import org.checkerframework.checker.mustcall.MustCallChecker;
import org.checkerframework.checker.mustcall.qual.CreatesMustCallFor;
import org.checkerframework.checker.mustcall.qual.MustCall;
import org.checkerframework.checker.mustcall.qual.MustCallUnknown;
import org.checkerframework.checker.mustcall.qual.NotOwning;
import org.checkerframework.checker.mustcall.qual.Owning;
import org.checkerframework.checker.mustcall.qual.PolyMustCall;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.resourceleak.MustCallConsistencyAnalyzer;
import org.checkerframework.checker.resourceleak.MustCallConsistencyAnalyzer.MethodExitKind;
import org.checkerframework.checker.resourceleak.ResourceLeakChecker;
import org.checkerframework.checker.resourceleak.ResourceLeakUtils;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.dataflow.analysis.ReturnStatementStore;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.BooleanLiteralNode;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFAbstractValue;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeSystemError;
import org.checkerframework.javacutil.TypesUtils;

/**
 * The visitor for the Resource Leak Checker. Responsible for checking that the rules for {@link
 * Owning} fields are satisfied, and for checking that {@link CreatesMustCallFor} overrides are
 * valid.
 */
public class RLCCalledMethodsVisitor extends CalledMethodsVisitor {

  /** True if errors related to static owning fields should be suppressed. */
  private final boolean permitStaticOwning;

  /**
   * Because CalledMethodsVisitor doesn't have a type parameter, we need a reference to the type
   * factory that has this static type to access the features that
   * RLCCalledMethodsAnnotatedTypeFactory implements but CalledMethodsAnnotatedTypeFactory does not.
   */
  private final RLCCalledMethodsAnnotatedTypeFactory rlTypeFactory;

  /** True if -AnoLightweightOwnership was supplied on the command line. */
  private final boolean noLightweightOwnership;

  /**
   * True if -AenableWpiForRlc was passed on the command line. See {@link
   * ResourceLeakChecker#ENABLE_WPI_FOR_RLC}.
   */
  private final boolean enableWpiForRlc;

  /**
   * Create the visitor.
   *
   * @param checker the type-checker associated with this visitor
   */
  public RLCCalledMethodsVisitor(BaseTypeChecker checker) {
    super(checker);
    rlTypeFactory = (RLCCalledMethodsAnnotatedTypeFactory) atypeFactory;
    permitStaticOwning = checker.hasOption("permitStaticOwning");
    noLightweightOwnership = checker.hasOption("noLightweightOwnership");
    enableWpiForRlc = checker.hasOption(ResourceLeakChecker.ENABLE_WPI_FOR_RLC);
  }

  @Override
  protected RLCCalledMethodsAnnotatedTypeFactory createTypeFactory() {
    return new RLCCalledMethodsAnnotatedTypeFactory(checker);
  }

  @Override
  public void processMethodTree(String className, MethodTree tree) {
    ExecutableElement elt = TreeUtils.elementFromDeclaration(tree);
    MustCallAnnotatedTypeFactory mcAtf =
        rlTypeFactory.getTypeFactoryOfSubchecker(MustCallChecker.class);
    List<String> cmcfValues = getCreatesMustCallForValues(elt, mcAtf, rlTypeFactory);
    if (!cmcfValues.isEmpty()) {
      checkCreatesMustCallForOverrides(tree, elt, mcAtf, cmcfValues);
      checkCreatesMustCallForTargetsHaveNonEmptyMustCall(tree, mcAtf);
    }
    checkOwningOverrides(tree, elt, mcAtf);
    if (TreeUtils.isConstructor(tree)) {
      checkMustCallAliasAnnotationForConstructor(tree);
    } else {
      checkMustCallAliasAnnotationForMethod(tree, mcAtf);
    }
    super.processMethodTree(className, tree);
  }

  /**
   * Checks that any created must-call obligation has a declared type with a non-empty
   * {@code @MustCall} obligation.
   *
   * @param tree the method
   * @param mcAtf the type factory
   */
  private void checkCreatesMustCallForTargetsHaveNonEmptyMustCall(
      MethodTree tree, MustCallAnnotatedTypeFactory mcAtf) {
    // Get all the JavaExpressions for all CreatesMustCallFor annotations
    List<JavaExpression> createsMustCallExprs =
        CreatesMustCallForToJavaExpression.getCreatesMustCallForExpressionsAtMethodDeclaration(
            tree, mcAtf, mcAtf);
    for (JavaExpression targetExpr : createsMustCallExprs) {
      TypeMirror targetType = targetExpr.getType();
      TypeElement targetTypeElt =
          targetType.getKind() == TypeKind.DECLARED ? TypesUtils.getTypeElement(targetType) : null;
      List<String> mustCallValues;
      if (targetTypeElt != null) {
        AnnotationMirror mustCallAnno =
            mcAtf.getAnnotatedType(targetTypeElt).getPrimaryAnnotationInHierarchy(mcAtf.TOP);
        mustCallValues = rlTypeFactory.getMustCallValues(mustCallAnno);
      } else if (targetType instanceof TypeVariable typeVariable
          && (AnnotationUtils.containsSameByClass(
                  typeVariable.getAnnotationMirrors(), MustCall.class)
              || AnnotationUtils.containsSameByClass(
                  typeVariable.getAnnotationMirrors(), MustCallUnknown.class))) {
        // An explicit qualifier on a use of a type variable, as in `@MustCall({}) T target`,
        // overrides the bound.
        mustCallValues = ResourceLeakUtils.getMustCallValues(typeVariable, mcAtf);
        if (mustCallValues == null) {
          throw new BugInCF("No must-call values for " + typeVariable);
        }
      } else if (targetType instanceof TypeVariable typeVariable) {
        // A type variable has the must-call obligations of its upper bound, such as
        // `@MustCall("close") Object`, `Closeable`, or `Closeable & Comparable<T>`.
        AnnotatedTypeMirror bound = mcAtf.getAnnotatedType(typeVariable.asElement());
        while (bound instanceof AnnotatedTypeVariable boundVariable) {
          bound = boundVariable.getUpperBound();
        }
        mustCallValues = ResourceLeakUtils.getMustCallValues(bound, mcAtf);
      } else {
        // A primitive or array type has no must-call obligation.
        mustCallValues = List.of();
      }
      if (mustCallValues.isEmpty()
          && !ResourceLeakUtils.getCollectionOwnershipAnnotatedTypeFactory(rlTypeFactory)
              .isResourceCollection(targetExpr.getType())) {
        checker.reportError(
            tree,
            "creates.mustcall.for.invalid.target",
            targetExpr.toString(),
            targetExpr.getType().toString());
      }
    }
  }

  /**
   * Check that an overriding method does not reduce the number of created must-call obligations.
   *
   * @param tree overriding method
   * @param elt element for overriding method
   * @param mcAtf the type factory
   * @param cmcfValues must call values created by overriding method
   */
  private void checkCreatesMustCallForOverrides(
      MethodTree tree,
      ExecutableElement elt,
      MustCallAnnotatedTypeFactory mcAtf,
      List<String> cmcfValues) {
    // If this method overrides another method, it must create at least as many
    // obligations. Without this check, dynamic dispatch might allow e.g. a field to be
    // overwritten by a CMCF method, but the CMCF effect wouldn't occur.
    for (ExecutableElement overridden : ElementUtils.getOverriddenMethods(elt, this.types)) {
      List<String> overriddenCmcfValues =
          getCreatesMustCallForValues(overridden, mcAtf, rlTypeFactory);
      if (!overriddenCmcfValues.containsAll(cmcfValues)) {
        String foundCmcfValueString = String.join(", ", cmcfValues);
        String neededCmcfValueString = String.join(", ", overriddenCmcfValues);
        String actualClassname = ElementUtils.getEnclosingClassName(elt);
        String overriddenClassname = ElementUtils.getEnclosingClassName(overridden);
        checker.reportError(
            tree,
            "creates.mustcall.for.override.invalid",
            actualClassname + "#" + elt,
            overriddenClassname + "#" + overridden,
            foundCmcfValueString,
            neededCmcfValueString);
      }
    }
  }

  /**
   * Checks that overrides respect behavioral subtyping for @Owning and @NotOwning annotations. In
   * particular, checks that 1) if an overridden method has an @Owning parameter, then that
   * parameter is @Owning in the overrider, and 2) if an overridden method has an @NotOwning return,
   * then the overrider also has an @NotOwning return.
   *
   * <p>Neither check applies if the overrider's parameter or return type has no must-call
   * obligations, since a value of that type has nothing to own. For example, if {@code Source<T>}
   * declares {@code @NotOwning T get()}, then {@code get()} in an implementation of {@code
   * Source<String>} doesn't need to be annotated with {@code @NotOwning}.
   *
   * @param tree overriding method, for error reporting
   * @param overrider element for overriding method
   * @param mcAtf the type factory
   */
  private void checkOwningOverrides(
      MethodTree tree, ExecutableElement overrider, MustCallAnnotatedTypeFactory mcAtf) {
    for (ExecutableElement overridden : ElementUtils.getOverriddenMethods(overrider, this.types)) {
      // Check for @Owning parameters. Must use an explicitly-indexed for loop so that the
      // same parameter index can be accessed in the overrider's parameter list, which is
      // the same length.
      for (int i = 0; i < overridden.getParameters().size(); i++) {
        if (mcAtf.getDeclAnnotation(overridden.getParameters().get(i), Owning.class) != null) {
          if (mcAtf.getDeclAnnotation(overrider.getParameters().get(i), Owning.class) == null
              && !rlTypeFactory.hasEmptyMustCallType(
                  mcAtf.getAnnotatedType(overrider).getParameterTypes().get(i))) {
            checker.reportError(
                tree,
                "owning.override.param",
                overrider.getParameters().get(i).getSimpleName().toString(),
                overrider.getSimpleName().toString(),
                ElementUtils.getEnclosingClassName(overrider),
                overridden.getSimpleName().toString(),
                ElementUtils.getEnclosingClassName(overridden));
          }
        }
      }
      // Check for @NotOwning returns.
      if (mcAtf.getDeclAnnotation(overridden, NotOwning.class) != null
          && mcAtf.getDeclAnnotation(overrider, NotOwning.class) == null
          && !rlTypeFactory.hasEmptyMustCallType(
              mcAtf.getAnnotatedType(overrider).getReturnType())) {
        checker.reportError(
            tree,
            "owning.override.return",
            overrider.getSimpleName().toString(),
            ElementUtils.getEnclosingClassName(overrider),
            overridden.getSimpleName().toString(),
            ElementUtils.getEnclosingClassName(overridden));
      }
    }
  }

  /**
   * If a {@code @MustCallAlias} annotation appears in a method declaration, it must appear as an
   * annotation on both the return type and a parameter type.
   *
   * <p>The return type is checked if it is annotated with {@code @PolyMustCall} because the Must
   * Call Checker treats {@code @MustCallAlias} as an alias of {@code @PolyMustCall}.
   *
   * @param tree the method declaration
   * @param mcAtf the MustCallAnnotatedTypeFactory
   */
  private void checkMustCallAliasAnnotationForMethod(
      MethodTree tree, MustCallAnnotatedTypeFactory mcAtf) {

    Element paramWithMustCallAliasAnno = getParameterWithMustCallAliasAnno(tree);
    boolean isMustCallAliasAnnoOnParameter = paramWithMustCallAliasAnno != null;

    if (TreeUtils.isVoidReturn(tree) && isMustCallAliasAnnoOnParameter) {
      checker.reportWarning(
          tree, "mustcallalias.method.return.and.param", "this method has a void return");
      return;
    }

    AnnotatedTypeMirror returnType = mcAtf.getMethodReturnType(tree);
    boolean isMustCallAliasAnnoOnReturnType = returnType.hasPrimaryAnnotation(PolyMustCall.class);
    checkMustCallAliasAnnoMismatch(
        paramWithMustCallAliasAnno, isMustCallAliasAnnoOnReturnType, tree);
  }

  /**
   * Given a constructor, a {@code @MustCallAlias} must appear in both the list of parameters and as
   * an annotation on the constructor itself, if it is to appear at all.
   *
   * <p>That is, a {@code @MustCallAlias} annotation must appear on both the constructor and its
   * parameter list, or not at all.
   *
   * @param tree the constructor
   */
  private void checkMustCallAliasAnnotationForConstructor(MethodTree tree) {
    ExecutableElement constructorDecl = TreeUtils.elementFromDeclaration(tree);
    boolean isMustCallAliasAnnoOnConstructor =
        constructorDecl != null && rlTypeFactory.hasMustCallAlias(constructorDecl);
    Element paramWithMustCallAliasAnno = getParameterWithMustCallAliasAnno(tree);
    checkMustCallAliasAnnoMismatch(
        paramWithMustCallAliasAnno, isMustCallAliasAnnoOnConstructor, tree);
  }

  /**
   * Construct the warning message for the case where a {@code @MustCallAlias} annotation does not
   * appear in pairs in a method or constructor declaration.
   *
   * <p>If a parameter of a method or a constructor is annotated with a {@code @MustCallAlias}
   * annotation, the return type (for a method) should also be annotated with
   * {@code @MustCallAlias}. In the case of a constructor, which has no return type, a
   * {@code @MustCallAlias} annotation must appear on its declaration.
   *
   * @param paramWithMustCallAliasAnno a parameter with a {@code @MustCallAlias} annotation, or null
   *     if there are none
   * @param isMustCallAliasAnnoOnMethodOrConstructorDecl true if and only if a
   *     {@code @MustCallAlias} annotation appears on a method or constructor declaration
   * @param tree the method or constructor declaration
   */
  private void checkMustCallAliasAnnoMismatch(
      @Nullable Element paramWithMustCallAliasAnno,
      boolean isMustCallAliasAnnoOnMethodOrConstructorDecl,
      MethodTree tree) {
    boolean isMustCallAliasAnnotationOnParameter = paramWithMustCallAliasAnno != null;
    if (isMustCallAliasAnnotationOnParameter != isMustCallAliasAnnoOnMethodOrConstructorDecl) {
      String locationOfCheck = TreeUtils.isClassTree(tree) ? "this constructor" : "the return type";
      String message =
          isMustCallAliasAnnotationOnParameter
              ? String.format(
                  "there is no @MustCallAlias annotation on %s, even though the parameter %s is"
                      + " annotated with @MustCallAlias",
                  locationOfCheck, paramWithMustCallAliasAnno)
              : "no parameter has a @MustCallAlias annotation, even though the return type is"
                  + " annotated with @MustCallAlias";
      checker.reportWarning(tree, "mustcallalias.method.return.and.param", message);
    }
  }

  /**
   * Given a method and its parameter list, look through each of the parameters and see if any are
   * annotated with the {@code @MustCallAlias} annotation.
   *
   * <p>Return the first parameter that is annotated with {@code @MustCallAlias}, otherwise return
   * null.
   *
   * @param tree the method declaration
   * @return the first parameter that is annotated with {@code @MustCallAlias}, or null if there is
   *     none
   */
  private @Nullable Element getParameterWithMustCallAliasAnno(MethodTree tree) {
    VariableTree receiverParameter = tree.getReceiverParameter();
    if (receiverParameter != null && rlTypeFactory.hasMustCallAlias(receiverParameter)) {
      return TreeUtils.elementFromDeclaration(receiverParameter);
    }
    for (VariableTree param : tree.getParameters()) {
      if (rlTypeFactory.hasMustCallAlias(param)) {
        return TreeUtils.elementFromDeclaration(param);
      }
    }
    return null;
  }

  @Override
  protected boolean shouldPerformContractInference() {
    return atypeFactory.getWholeProgramInference() != null && isWpiEnabledForRLC();
  }

  /**
   * Returns the {@link CreatesMustCallFor#value} element/argument of the given @CreatesMustCallFor
   * annotation, or "this" if there is none.
   *
   * <p>Does no viewpoint-adaptation.
   *
   * @param createsMustCallFor an @CreatesMustCallFor annotation
   * @param mcAtf a MustCallAnnotatedTypeFactory, to source the value element
   * @return the string value
   */
  private static String getCreatesMustCallForValue(
      AnnotationMirror createsMustCallFor, MustCallAnnotatedTypeFactory mcAtf) {
    return AnnotationUtils.getElementValue(
        createsMustCallFor, mcAtf.getCreatesMustCallForValueElement(), String.class, "this");
  }

  /**
   * Returns all the {@link CreatesMustCallFor#value} elements/arguments of all @CreatesMustCallFor
   * annotations on the given element.
   *
   * <p>Does no viewpoint-adaptation, unlike {@link
   * CreatesMustCallForToJavaExpression#getCreatesMustCallForExpressionsAtInvocation} which does.
   *
   * @param elt an executable element
   * @param mcAtf a MustCallAnnotatedTypeFactory, to source the value element
   * @param atypeFactory a RLCCalledMethodsAnnotatedTypeFactory
   * @return the literal strings present in the @CreatesMustCallFor annotation(s) of that element,
   *     substituting the default "this" for empty annotations. This method returns the empty list
   *     iff there are no @CreatesMustCallFor annotations on elt. The returned list is always
   *     modifiable if it is non-empty.
   */
  public static List<String> getCreatesMustCallForValues(
      ExecutableElement elt,
      MustCallAnnotatedTypeFactory mcAtf,
      RLCCalledMethodsAnnotatedTypeFactory atypeFactory) {
    AnnotationMirror createsMustCallForList =
        atypeFactory.getDeclAnnotation(elt, CreatesMustCallFor.List.class);
    List<String> result = new ArrayList<>(4);
    if (createsMustCallForList != null) {
      List<AnnotationMirror> createsMustCallFors =
          AnnotationUtils.getElementValueArray(
              createsMustCallForList,
              mcAtf.getCreatesMustCallForListValueElement(),
              AnnotationMirror.class);
      for (AnnotationMirror cmcf : createsMustCallFors) {
        result.add(getCreatesMustCallForValue(cmcf, mcAtf));
      }
    }
    AnnotationMirror createsMustCallFor =
        atypeFactory.getDeclAnnotation(elt, CreatesMustCallFor.class);
    if (createsMustCallFor != null) {
      result.add(getCreatesMustCallForValue(createsMustCallFor, mcAtf));
    }
    return result;
  }

  /**
   * Returns all {@link EnsuresCalledMethods} annotations on an element.
   *
   * @param elt an executable element that might have {@link EnsuresCalledMethods} annotations
   * @param atypeFactory a {@link RLCCalledMethodsAnnotatedTypeFactory}
   * @return a set of {@link EnsuresCalledMethods} annotations
   */
  @Pure
  private static AnnotationMirrorSet getEnsuresCalledMethodsAnnotations(
      ExecutableElement elt, RLCCalledMethodsAnnotatedTypeFactory atypeFactory) {
    AnnotationMirror ensuresCalledMethodsAnnos =
        atypeFactory.getDeclAnnotation(elt, EnsuresCalledMethods.List.class);
    AnnotationMirrorSet result = new AnnotationMirrorSet();
    if (ensuresCalledMethodsAnnos != null) {
      result.addAll(
          AnnotationUtils.getElementValueArray(
              ensuresCalledMethodsAnnos,
              atypeFactory.getEnsuresCalledMethodsListValueElement(),
              AnnotationMirror.class));
    }
    AnnotationMirror ensuresCalledMethod =
        atypeFactory.getDeclAnnotation(elt, EnsuresCalledMethods.class);
    if (ensuresCalledMethod != null) {
      result.add(ensuresCalledMethod);
    }
    return result;
  }

  @Override
  public Void visitVariable(VariableTree tree, Void p) {
    VariableElement varElement = TreeUtils.elementFromDeclaration(tree);

    if (varElement.getKind().isField()
        && !noLightweightOwnership
        && rlTypeFactory.getDeclAnnotation(varElement, Owning.class) != null) {
      checkOwningField(varElement);
    }

    return super.visitVariable(tree, p);
  }

  /**
   * Under {@code -AcountMustCall}, the owning fields that the checker counted, each with its
   * must-call methods.
   */
  private final Map<VariableElement, List<String>> countedOwningFields = new LinkedHashMap<>();

  /**
   * Under {@code -AcountMustCall}, the postconditions about owning fields and formal parameters
   * that their methods do not fulfill. {@link #countFailedFieldPostconditions} counts them.
   */
  private final List<FailedPostcondition> failedPostconditions = new ArrayList<>();

  /**
   * Under {@code -AcountMustCall}, the calls in the body of each method and constructor whose
   * source code the checker has processed.
   */
  private final Map<ExecutableElement, List<ReachedCall>> callsInBody = new HashMap<>();

  /**
   * Under {@code -AcountMustCall}, the classes whose source code the checker has processed,
   * including local and anonymous classes.
   */
  private final List<TypeElement> sourceClasses = new ArrayList<>();

  /** A cache for {@link #dispatchTargets}. */
  private final Map<ExecutableElement, Set<ExecutableElement>> dispatchTargetsCache =
      new HashMap<>();

  /**
   * An obligation that must be satisfied by a destructor. Helper type for {@link
   * #checkOwningField(VariableElement)}.
   *
   * @param mustCallMethod the method that must be called on the field
   * @param exitKind when the method must be called
   */
  /*package-private*/ record DestructorObligation(String mustCallMethod, MethodExitKind exitKind) {}

  @Override
  protected void checkPostcondition(
      MethodTree methodTree, AnnotationMirror annotation, JavaExpression expression) {
    super.checkPostcondition(methodTree, annotation, expression);
    if (checker.hasOption(ResourceLeakChecker.COUNT_MUST_CALL)) {
      recordFailedPostcondition(
          methodTree, expression, annotation, atypeFactory.getRegularExitStore(methodTree));
    }
  }

  @Override
  protected void checkConditionalPostcondition(
      MethodTree methodTree,
      AnnotationMirror annotation,
      JavaExpression expression,
      boolean result) {
    super.checkConditionalPostcondition(methodTree, annotation, expression, result);
    if (!checker.hasOption(ResourceLeakChecker.COUNT_MUST_CALL)
        || !TypesUtils.isBooleanType(TreeUtils.typeOf(methodTree.getReturnType()))) {
      return;
    }
    for (ReturnStatementStore<?, ?> returnStore :
        atypeFactory.getReturnStatementStores(methodTree)) {
      TransferResult<?, ?> transferResult = returnStore.transferResult();
      if (transferResult == null) {
        // The return statement is unreachable.
        continue;
      }
      // A return statement whose result is a boolean literal other than `result` need not satisfy
      // the postcondition.
      if (returnStore.returnNode().getResult() instanceof BooleanLiteralNode literal
          && literal.getValue() != result) {
        continue;
      }
      recordFailedPostcondition(
          methodTree,
          expression,
          annotation,
          (CFAbstractStore<?, ?>)
              (result ? transferResult.getThenStore() : transferResult.getElseStore()));
    }
  }

  @Override
  protected void checkExceptionalPostcondition(
      EnsuresCalledMethodOnExceptionContract postcond, MethodTree tree) {
    super.checkExceptionalPostcondition(postcond, tree);
    if (!checker.hasOption(ResourceLeakChecker.COUNT_MUST_CALL)) {
      return;
    }
    CFAbstractStore<?, ?> exitStore = atypeFactory.getExceptionalExitStore(tree);
    if (exitStore == null) {
      // The method cannot throw an exception.
      return;
    }
    JavaExpression expression;
    try {
      expression = StringToJavaExpression.atMethodBody(postcond.expression(), tree, checker);
    } catch (JavaExpressionParseException ex) {
      // The superclass reports an invalid expression.
      return;
    }
    recordFailedPostcondition(
        tree, expression, rlTypeFactory.createCalledMethods(postcond.method()), exitStore);
  }

  /**
   * Record that the postcondition of {@code methodTree} about {@code expression} fails, if the
   * expression is an owning field or a formal parameter and the postcondition promises a must-call
   * method of it that {@code exitStore} does not guarantee was called. {@link
   * #countFailedFieldPostconditions} later counts the failure against an owning field.
   *
   * @param methodTree a method that declares a postcondition
   * @param expression the expression in the postcondition
   * @param annotation the postcondition's called-methods annotation
   * @param exitStore a store at an exit of the method to which the postcondition applies, or null
   *     if that exit is unreachable
   */
  private void recordFailedPostcondition(
      MethodTree methodTree,
      JavaExpression expression,
      AnnotationMirror annotation,
      @Nullable CFAbstractStore<?, ?> exitStore) {
    if (!checker.hasOption(ResourceLeakChecker.COUNT_MUST_CALL) || exitStore == null) {
      return;
    }
    VariableElement variable;
    if (expression instanceof FieldAccess fieldAccess
        && rlTypeFactory.hasOwning(fieldAccess.getField())) {
      variable = fieldAccess.getField();
    } else if (expression instanceof LocalVariable localVariable
        && localVariable.getElement().getKind() == ElementKind.PARAMETER) {
      variable = localVariable.getElement();
    } else {
      return;
    }
    ExecutableElement methodElt = TreeUtils.elementFromDeclaration(methodTree);
    if (methodElt == null) {
      return;
    }
    CFAbstractValue<? extends @Nullable Object> value = exitStore.getValue(expression);
    AnnotationMirror inferred =
        value == null
            ? null
            : qualHierarchy.findAnnotationInSameHierarchy(value.getAnnotations(), annotation);
    Set<String> unfulfilled = new LinkedHashSet<>();
    for (String requiredMethod : rlTypeFactory.getMustCallValues(variable)) {
      AnnotationMirror required = rlTypeFactory.createCalledMethods(requiredMethod);
      if (qualHierarchy.isSubtypeQualifiersOnly(annotation, required)
          && (inferred == null || !checkContract(expression, required, inferred, exitStore))) {
        unfulfilled.add(requiredMethod);
      }
    }
    if (!unfulfilled.isEmpty()) {
      failedPostconditions.add(new FailedPostcondition(methodElt, variable, unfulfilled));
    }
  }

  /**
   * A postcondition that its method does not fulfill.
   *
   * @param method the method that declares the postcondition
   * @param variable the owning field or formal parameter that the postcondition is about
   * @param unfulfilledMethods the must-call methods of {@code variable} that the postcondition
   *     promises are called, but that {@code method} might not call
   */
  private record FailedPostcondition(
      ExecutableElement method, VariableElement variable, Set<String> unfulfilledMethods) {}

  /**
   * Record as failed the obligation of each owning field that the checker counted, if a destructor
   * of the field's class is, or calls, a method whose postcondition about the field fails. A
   * failing postcondition about a formal parameter counts against each such field that the
   * parameter can hold, because the destructor might pass the field as the argument. Each call of
   * this method counts the failures that the checker recorded since the previous call; the {@link
   * ResourceLeakChecker} calls it after the checker has processed every class, so that the search
   * for calls from a destructor sees every class.
   */
  public void countFailedFieldPostconditions() {
    if (failedPostconditions.isEmpty()) {
      return;
    }
    dispatchTargetsCache.clear();
    ResourceLeakChecker rlc = ResourceLeakUtils.getResourceLeakChecker(checker);
    for (Map.Entry<VariableElement, List<String>> entry : countedOwningFields.entrySet()) {
      VariableElement field = entry.getKey();
      List<String> fieldMustCallValues = entry.getValue();
      for (FailedPostcondition failure : failedPostconditions) {
        if (canHold(failure.variable(), field)
            && !Collections.disjoint(failure.unfulfilledMethods(), fieldMustCallValues)
            && isCalledByDestructor(failure.method(), field)) {
          rlc.countFailedObligation(field);
          break;
        }
      }
    }
    failedPostconditions.clear();
  }

  /**
   * Returns true if {@code variable} is {@code field}, or is a formal parameter whose type can hold
   * the value of {@code field}.
   *
   * @param variable an owning field or a formal parameter
   * @param field an owning field
   * @return true if {@code variable} can hold the value of {@code field}
   */
  private boolean canHold(VariableElement variable, VariableElement field) {
    if (variable.equals(field)) {
      return true;
    }
    return variable.getKind() == ElementKind.PARAMETER
        && types.isAssignable(types.erasure(field.asType()), types.erasure(variable.asType()));
  }

  /**
   * A call that the search in {@link #isCalledByDestructor} reaches.
   *
   * @param callee the invoked method or constructor
   * @param isVirtual true if the call can dispatch to a method that overrides {@code callee}
   */
  private record ReachedCall(ExecutableElement callee, boolean isVirtual) {}

  /**
   * Under {@code -AcountMustCall}, records each class in the top-level class that {@code path}
   * leads to, including local and anonymous classes, and the calls in the body of each method and
   * constructor of each such class. Then type-checks the top-level class. This method records the
   * calls now because {@link #isCalledByDestructor} runs after the checker has processed every
   * class, and by then javac has transformed the trees of the classes that it processed earlier.
   *
   * @param path the path to a top-level class
   */
  @Override
  public void visit(TreePath path) {
    if (checker.hasOption(ResourceLeakChecker.COUNT_MUST_CALL)) {
      new TreeScanner<Void, Void>() {
        @Override
        public Void visitClass(ClassTree tree, Void p) {
          TypeElement classElt = TreeUtils.elementFromDeclaration(tree);
          if (classElt != null) {
            sourceClasses.add(classElt);
          }
          return super.visitClass(tree, p);
        }

        @Override
        public Void visitMethod(MethodTree tree, Void p) {
          ExecutableElement methodElt = TreeUtils.elementFromDeclaration(tree);
          BlockTree body = tree.getBody();
          if (methodElt != null && body != null) {
            List<ReachedCall> calls = new ArrayList<>();
            new CallCollector(calls).scan(body, null);
            callsInBody.put(methodElt, calls);
          }
          // Continue, to record the local and anonymous classes in the body.
          return super.visitMethod(tree, p);
        }
      }.scan(path.getLeaf(), null);
    }
    super.visit(path);
  }

  /**
   * Collects the calls in a method body. It omits the calls in the bodies of lambda expressions and
   * of local and anonymous classes, because they do not run when the method body runs, and the
   * verification of the method body does not rely on their postconditions.
   */
  private static class CallCollector extends TreeScanner<Void, Void> {

    /** The calls collected so far. */
    private final List<ReachedCall> calls;

    /**
     * Creates a CallCollector.
     *
     * @param calls the list to which to add the calls
     */
    CallCollector(List<ReachedCall> calls) {
      this.calls = calls;
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
      ExecutableElement callee = TreeUtils.elementFromUse(tree);
      calls.add(new ReachedCall(callee, isVirtualCall(tree, callee)));
      return super.visitMethodInvocation(tree, p);
    }

    @Override
    public Void visitNewClass(NewClassTree tree, Void p) {
      // A constructor's postconditions also apply at the call site.
      calls.add(new ReachedCall(TreeUtils.elementFromUse(tree), false));
      return super.visitNewClass(tree, p);
    }

    @Override
    public Void visitLambdaExpression(LambdaExpressionTree tree, Void p) {
      return null;
    }

    @Override
    public Void visitClass(ClassTree tree, Void p) {
      return null;
    }
  }

  /**
   * Return true if {@code method} is a destructor of the class that declares {@code field}, or if
   * such a destructor calls {@code method} directly or through a chain of calls. The calls include
   * constructor invocations. The chain follows only methods and constructors whose source code the
   * checker has processed. A virtual call to a method can dispatch to the method's implementation
   * in any subclass, so the chain also follows such implementations, including one that a subclass
   * inherits. The chain does not follow calls in the bodies of lambda expressions or of local and
   * anonymous classes, because the verification of the calling method does not rely on the
   * postconditions of such calls.
   *
   * @param method a method
   * @param field an owning field
   * @return true if a destructor of the class that declares {@code field} calls {@code method},
   *     directly or indirectly, or is {@code method}
   */
  private boolean isCalledByDestructor(ExecutableElement method, VariableElement field) {
    Element enclosingClass = field.getEnclosingElement();
    List<String> destructorNames = rlTypeFactory.getMustCallValues(enclosingClass);
    Deque<ReachedCall> worklist = new ArrayDeque<>();
    for (Element member : enclosingClass.getEnclosedElements()) {
      if (member.getKind() == ElementKind.METHOD
          && destructorNames.contains(member.getSimpleName().toString())) {
        // A destructor is invoked virtually.
        worklist.add(new ReachedCall((ExecutableElement) member, true));
      }
    }
    Set<ReachedCall> seen = new HashSet<>();
    while (!worklist.isEmpty()) {
      ReachedCall call = worklist.remove();
      if (!seen.add(call)) {
        continue;
      }
      ExecutableElement reached = call.callee();
      if (call.isVirtual()) {
        for (ExecutableElement target : dispatchTargets(reached)) {
          worklist.add(new ReachedCall(target, false));
        }
      } else if (reached.equals(method)) {
        return true;
      } else {
        worklist.addAll(callsInBody.getOrDefault(reached, List.of()));
      }
    }
    return false;
  }

  /**
   * Returns the methods to which a virtual call of {@code method} can dispatch: the implementation
   * of {@code method} in each class whose source code the checker has processed and that is a
   * subtype of the class that declares {@code method}.
   *
   * @param method a method
   * @return the implementations of {@code method} in the classes whose source code the checker has
   *     processed
   */
  private Set<ExecutableElement> dispatchTargets(ExecutableElement method) {
    return dispatchTargetsCache.computeIfAbsent(
        method,
        m -> {
          TypeMirror declaringType = types.erasure(m.getEnclosingElement().asType());
          com.sun.tools.javac.code.Types javacTypes =
              com.sun.tools.javac.code.Types.instance(
                  ((JavacProcessingEnvironment) checker.getProcessingEnvironment()).getContext());
          Set<ExecutableElement> result = new LinkedHashSet<>();
          for (TypeElement sourceClass : sourceClasses) {
            if (types.isSubtype(types.erasure(sourceClass.asType()), declaringType)) {
              MethodSymbol implementation =
                  ((MethodSymbol) m).implementation((TypeSymbol) sourceClass, javacTypes, true);
              if (implementation != null) {
                result.add(implementation);
              }
            }
          }
          return result;
        });
  }

  /**
   * Returns true if the given invocation of {@code callee} can dispatch to a method that overrides
   * {@code callee}.
   *
   * @param tree a method invocation
   * @param callee the method that {@code tree} invokes
   * @return true if {@code tree} can dispatch to a method that overrides {@code callee}
   */
  private static boolean isVirtualCall(MethodInvocationTree tree, ExecutableElement callee) {
    Set<Modifier> modifiers = callee.getModifiers();
    if (callee.getKind() != ElementKind.METHOD
        || modifiers.contains(Modifier.STATIC)
        || modifiers.contains(Modifier.PRIVATE)
        || modifiers.contains(Modifier.FINAL)) {
      return false;
    }
    // A call through `super` or `Outer.super` is nonvirtual.
    ExpressionTree receiver = TreeUtils.getReceiverTree(tree);
    if (receiver instanceof IdentifierTree ident) {
      return !ident.getName().contentEquals("super");
    } else if (receiver instanceof MemberSelectTree select) {
      return !select.getIdentifier().contentEquals("super");
    } else {
      return true;
    }
  }

  /**
   * Checks validity of a field {@code field} with an {@code @}{@link Owning} annotation. Say the
   * type of {@code field} is {@code @MustCall("m")}. This method checks that the enclosing class of
   * {@code field} has a type {@code @MustCall("m2")} for some method {@code m2}, and that {@code
   * m2} has an annotation {@code @EnsuresCalledMethods(value = "this.field", methods = "m")},
   * guaranteeing that the {@code @MustCall} obligation of the field will be satisfied.
   *
   * @param field the declaration of the field to check
   */
  private void checkOwningField(VariableElement field) {

    Set<Modifier> modifiers = field.getModifiers();
    if (modifiers.contains(Modifier.STATIC)) {
      if (permitStaticOwning) {
        return;
      }
      if (modifiers.contains(Modifier.FINAL)) {
        return;
      }
    }

    List<String> mustCallObligationsOfOwningField = rlTypeFactory.getMustCallValues(field);

    if (mustCallObligationsOfOwningField.isEmpty()) {
      return;
    }

    ResourceLeakChecker rlc = ResourceLeakUtils.getResourceLeakChecker(checker);
    if (rlc.countFoundObligation(field, field.asType()) != null) {
      countedOwningFields.put(field, mustCallObligationsOfOwningField);
    }

    // This value is side-effected.
    Set<DestructorObligation> unsatisfiedMustCallObligationsOfOwningField = new LinkedHashSet<>();
    for (String mustCallMethod : mustCallObligationsOfOwningField) {
      for (MustCallConsistencyAnalyzer.MethodExitKind exitKind :
          MustCallConsistencyAnalyzer.MethodExitKind.values()) {
        unsatisfiedMustCallObligationsOfOwningField.add(
            new DestructorObligation(mustCallMethod, exitKind));
      }
    }

    String error;
    Element enclosingElement = field.getEnclosingElement();
    List<String> enclosingMustCallValues = rlTypeFactory.getMustCallValues(enclosingElement);

    if (enclosingMustCallValues == null) {
      error =
          " The enclosing element "
              + ElementUtils.getQualifiedName(enclosingElement)
              + " doesn't have a @MustCall annotation";
    } else if (enclosingMustCallValues.isEmpty()) {
      error =
          " The enclosing element "
              + ElementUtils.getQualifiedName(enclosingElement)
              + " has an empty @MustCall annotation";
    } else {
      error = " [[checkOwningField() did not find a reason!]]"; // should be reassigned
      List<? extends Element> siblingsOfOwningField = enclosingElement.getEnclosedElements();
      for (Element siblingElement : siblingsOfOwningField) {
        if (siblingElement.getKind() == ElementKind.METHOD
            && enclosingMustCallValues.contains(siblingElement.getSimpleName().toString())) {

          ExecutableElement siblingMethod = (ExecutableElement) siblingElement;

          AnnotationMirrorSet allEnsuresCalledMethodsAnnos =
              getEnsuresCalledMethodsAnnotations(siblingMethod, rlTypeFactory);
          for (AnnotationMirror ensuresCalledMethodsAnno : allEnsuresCalledMethodsAnnos) {
            List<String> values =
                AnnotationUtils.getElementValueArray(
                    ensuresCalledMethodsAnno,
                    rlTypeFactory.ensuresCalledMethodsValueElement,
                    String.class);
            for (String value : values) {
              if (expressionIsFieldAccess(value, field)) {
                List<String> methods =
                    AnnotationUtils.getElementValueArray(
                        ensuresCalledMethodsAnno,
                        rlTypeFactory.ensuresCalledMethodsMethodsElement,
                        String.class);
                for (String method : methods) {
                  unsatisfiedMustCallObligationsOfOwningField.remove(
                      new DestructorObligation(
                          method, MustCallConsistencyAnalyzer.MethodExitKind.NORMAL_RETURN));
                }
              }
            }

            Set<EnsuresCalledMethodOnExceptionContract> exceptionalPostconds =
                rlTypeFactory.getExceptionalPostconditions(siblingMethod);
            for (EnsuresCalledMethodOnExceptionContract postcond : exceptionalPostconds) {
              if (expressionIsFieldAccess(postcond.expression(), field)) {
                unsatisfiedMustCallObligationsOfOwningField.remove(
                    new DestructorObligation(
                        postcond.method(),
                        MustCallConsistencyAnalyzer.MethodExitKind.EXCEPTIONAL_EXIT));
              }
            }

            // Optimization: stop early as soon as we've exhausted the list of
            // obligations.
            if (unsatisfiedMustCallObligationsOfOwningField.isEmpty()) {
              return;
            }
          }

          if (!unsatisfiedMustCallObligationsOfOwningField.isEmpty()) {
            // This variable could be set immediately before reporting the error, but
            // IMO it is more clear to set it here.
            error =
                "Postconditions written on MustCall methods are missing: "
                    + formatMissingMustCallMethodPostconditions(
                        field, unsatisfiedMustCallObligationsOfOwningField);
          }
        }
      }
    }

    if (!unsatisfiedMustCallObligationsOfOwningField.isEmpty()) {
      Set<String> missingMethods = new LinkedHashSet<>();
      for (DestructorObligation obligation : unsatisfiedMustCallObligationsOfOwningField) {
        missingMethods.add(obligation.mustCallMethod);
      }

      rlc.countFailedObligation(field);
      // The checker counts a failure even if -AskipUses suppresses its diagnostic.
      if (!checker.shouldSkipUses(field)) {
        checker.reportError(
            field,
            "required.method.not.called",
            MustCallConsistencyAnalyzer.formatMissingMustCallMethods(
                new ArrayList<>(missingMethods)),
            "field " + field.getSimpleName().toString(),
            field.asType().toString(),
            error);
      }
    }
  }

  /**
   * Determine if the given expression {@code e} refers to {@code this.field}.
   *
   * @param e the expression
   * @param field the field
   * @return true if {@code e} refers to {@code this.field}
   */
  private boolean expressionIsFieldAccess(String e, VariableElement field) {
    try {
      JavaExpression je = StringToJavaExpression.atFieldDecl(e, field, this.checker);
      return je instanceof FieldAccess fa && fa.getField().equals(field);
    } catch (JavaExpressionParseException ex) {
      // The parsing error will be reported elsewhere, assuming e was derived from an
      // annotation.
      return false;
    }
  }

  /**
   * Checks if WPI is enabled for the Resource Leak Checker inference. See {@link
   * ResourceLeakChecker#ENABLE_WPI_FOR_RLC}.
   *
   * @return true if WPI is enabled for the Resource Leak Checker
   */
  protected boolean isWpiEnabledForRLC() {
    return enableWpiForRlc;
  }

  /**
   * Formats a list of must-call method postconditions to be printed in an error message.
   *
   * @param field the value whose methods must be called
   * @param mustCallVal the list of must-call strings
   * @return a formatted string
   */
  /*package-private*/ static String formatMissingMustCallMethodPostconditions(
      Element field, Set<DestructorObligation> mustCallVal) {
    int size = mustCallVal.size();
    if (size == 0) {
      throw new TypeSystemError("empty mustCallVal " + mustCallVal);
    }
    String fieldName = field.getSimpleName().toString();
    return mustCallVal.stream()
        .map(o ->
            postconditionAnnotationFor(o.exitKind)
                + "(value = \""
                + fieldName
                + "\", methods = \""
                + o.mustCallMethod
                + "\")")
        .collect(Collectors.joining(", "));
  }

  /**
   * Format a must-call postcondition to be printed in an error message.
   *
   * @param exitKind the kind of method exit
   * @return the name of the annotation
   */
  private static String postconditionAnnotationFor(
      MustCallConsistencyAnalyzer.MethodExitKind exitKind) {
    return switch (exitKind) {
      case NORMAL_RETURN -> "@EnsuresCalledMethods";
      case EXCEPTIONAL_EXIT -> "@EnsuresCalledMethodsOnException";
    };
  }
}
