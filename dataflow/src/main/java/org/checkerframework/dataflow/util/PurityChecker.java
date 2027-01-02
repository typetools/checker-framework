package org.checkerframework.dataflow.util;

import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.modifiability.qual.IteratorPolyMod;
import org.checkerframework.checker.modifiability.qual.Modifiable;
import org.checkerframework.checker.modifiability.qual.Shrinkable;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * A visitor that determines the purity (as defined by {@link
 * org.checkerframework.dataflow.qual.SideEffectFree}, {@link
 * org.checkerframework.dataflow.qual.Deterministic}, and {@link
 * org.checkerframework.dataflow.qual.Pure}) of a statement or expression. The entry point is method
 * {@link #checkPurity}.
 *
 * <p>This class does not check {@link org.checkerframework.dataflow.qual.SideEffectsOnly}, which is
 * the other purity annotation. Verifying {@code @SideEffectsOnly} requires parsing the Java
 * expressions in the annotation and viewpoint-adapting them at each call site, which this module
 * cannot do. {@code org.checkerframework.common.basetype.DisallowedSideEffects}, which {@code
 * BaseTypeVisitor} calls, checks {@code @SideEffectsOnly}.
 *
 * @see SideEffectFree
 * @see Deterministic
 * @see Pure
 */
public final class PurityChecker {

  /** Do not instantiate. */
  private PurityChecker() {
    throw new Error("Do not instantiate");
  }

  /**
   * Computes whether the given statement is side-effect-free, deterministic, or both. Returns a
   * result that can be queried.
   *
   * @param statement the statement to check
   * @param annoProvider the annotation provider
   * @param enclosingMethod the method declaration that lexically encloses {@code statement}, or
   *     null if none does. A call to the functional method of one of that method's
   *     functional-interface parameters has the purity that the method's callers required of the
   *     argument; see {@link #functionalParameterCallPurity(AnnotationProvider, ExpressionTree,
   *     ExecutableElement, MethodTree, ProcessingEnvironment)}. Pass the enclosing method for a
   *     lambda body too: the body is checked against the functional method that the lambda
   *     implements, but the enclosing method's parameters still hold values that its caller was
   *     required to check, whenever the lambda runs. Pass null for an arbitrary expression, which
   *     no method's contract governs.
   * @param env the processing environment; must be non-null if {@code enclosingMethod} is. If it is
   *     null, then every {@code close()} method that a try-with-resources statement calls is
   *     treated as having no purity annotation, because the method cannot be determined.
   * @param assumeSideEffectFree true if all methods should be assumed to be @SideEffectFree
   * @param assumeDeterministic true if all methods should be assumed to be @Deterministic
   * @param assumePureGetters true if all getter methods should be assumed to be @Pure
   * @return information about whether the given statement is side-effect-free, deterministic, or
   *     both
   */
  public static PurityResult checkPurity(
      TreePath statement,
      AnnotationProvider annoProvider,
      @Nullable MethodTree enclosingMethod,
      @Nullable ProcessingEnvironment env,
      boolean assumeSideEffectFree,
      boolean assumeDeterministic,
      boolean assumePureGetters) {
    return checkPurity(
        Collections.singletonList(statement),
        annoProvider,
        enclosingMethod,
        env,
        assumeSideEffectFree,
        assumeDeterministic,
        assumePureGetters);
  }

  /**
   * Computes whether the given statements, taken together, are side-effect-free, deterministic, or
   * both. Returns a result that can be queried.
   *
   * <p>Use this rather than calling {@link #checkPurity(TreePath, AnnotationProvider, MethodTree,
   * ProcessingEnvironment, boolean, boolean, boolean)} once per statement, for code that runs as a
   * unit but is not contiguous in the source code: a constructor together with the instance
   * initializers that run as part of it, for example.
   *
   * @param statements the statements to check
   * @param annoProvider the annotation provider
   * @param enclosingMethod the method declaration that lexically encloses {@code statements}, or
   *     null if none does; see {@link #checkPurity(TreePath, AnnotationProvider, MethodTree,
   *     ProcessingEnvironment, boolean, boolean, boolean)}
   * @param env the processing environment; must be non-null if {@code enclosingMethod} is; see
   *     {@link #checkPurity(TreePath, AnnotationProvider, MethodTree, ProcessingEnvironment,
   *     boolean, boolean, boolean)}
   * @param assumeSideEffectFree true if all methods should be assumed to be @SideEffectFree
   * @param assumeDeterministic true if all methods should be assumed to be @Deterministic
   * @param assumePureGetters true if all getter methods should be assumed to be @Pure
   * @return information about whether the given statements are side-effect-free, deterministic, or
   *     both
   */
  public static PurityResult checkPurity(
      List<TreePath> statements,
      AnnotationProvider annoProvider,
      @Nullable MethodTree enclosingMethod,
      @Nullable ProcessingEnvironment env,
      boolean assumeSideEffectFree,
      boolean assumeDeterministic,
      boolean assumePureGetters) {
    PurityCheckerHelper helper =
        new PurityCheckerHelper(
            annoProvider,
            enclosingMethod,
            env,
            assumeSideEffectFree,
            assumeDeterministic,
            assumePureGetters);
    for (TreePath statement : statements) {
      helper.scan(statement, null);
    }
    return helper.purityResult;
  }

  /**
   * Returns the purity that {@code method} requires of every argument passed to one of its
   * functional-interface parameters: the purity kinds of {@code method}'s own purity annotations,
   * plus side-effect-freedom if {@code method} has or inherits {@code @SideEffectsOnly}. The result
   * is one set that applies to all of {@code method}'s functional-interface parameters alike. It
   * depends only on {@code method}'s annotations, not on which parameter is in question, nor on
   * whether the body ever calls that parameter's functional method.
   *
   * <p>Per-parameter computations refine this set. At a call to {@code method}, an argument is not
   * required to have a kind that the parameter's functional method already promises, nor to be
   * deterministic if it is side-effect-free and returns no value. Within the body, a call to a
   * parameter's functional method can assume the purity computed by {@link
   * #functionalParameterPurity}, which also accounts for the methods that {@code method} overrides.
   *
   * <p>A {@code @SideEffectsOnly} method can modify the listed expressions, but each argument
   * passed to one of its functional-interface parameters is required to be side-effect-free. A
   * method inherits {@code @SideEffectsOnly} from the methods that it overrides, though
   * {@code @SideEffectsOnly} is not inherited as an annotation.
   *
   * @param annoProvider the annotation provider
   * @param method a method or constructor, or null
   * @param env the processing environment
   * @return the purity kinds that {@code method} requires of every argument to one of its
   *     functional-interface parameters; empty if {@code method} is null or has no purity
   *     annotation
   */
  public static @Modifiable @IteratorPolyMod EnumSet<PurityKind> functionalParameterKinds(
      AnnotationProvider annoProvider,
      @Nullable ExecutableElement method,
      ProcessingEnvironment env) {
    if (method == null) {
      return EnumSet.noneOf(PurityKind.class);
    }
    EnumSet<PurityKind> result = PurityUtils.getPurityKinds(annoProvider, method);
    if (!result.contains(PurityKind.SIDE_EFFECT_FREE)
        && hasOrInheritsSideEffectsOnly(annoProvider, method, env)) {
      result.add(PurityKind.SIDE_EFFECT_FREE);
    }
    return result;
  }

  /**
   * Returns true if {@code method} or a method that it overrides is annotated with {@link
   * SideEffectsOnly}.
   *
   * @param annoProvider the annotation provider
   * @param method a method or constructor
   * @param env the processing environment
   * @return true if a {@code @SideEffectsOnly} annotation applies to {@code method}
   */
  private static boolean hasOrInheritsSideEffectsOnly(
      AnnotationProvider annoProvider, ExecutableElement method, ProcessingEnvironment env) {
    if (annoProvider.getDeclAnnotation(method, SideEffectsOnly.class) != null) {
      return true;
    }
    for (ExecutableElement overridden :
        ElementUtils.getOverriddenMethods(method, env.getTypeUtils())) {
      if (annoProvider.getDeclAnnotation(overridden, SideEffectsOnly.class) != null) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the purity that a call of {@code invoked} on {@code expr} can be assumed to have beyond
   * {@code invoked}'s own annotations, if {@code expr} is an effectively final functional-interface
   * parameter of {@code method} and {@code invoked} is the functional method of {@code expr}'s type
   * (or overrides it); otherwise returns an empty set. See {@link #functionalParameterPurity(
   * AnnotationProvider, ExecutableElement, int, ProcessingEnvironment)}.
   *
   * <p>The code that such an expression denotes has the purity that {@code method} promises,
   * because at every call to {@code method} the argument was required to have it. Only the
   * functional method carries that guarantee; a default method such as {@code Function.andThen}
   * does not.
   *
   * @param annoProvider the annotation provider
   * @param expr an expression, or null
   * @param invoked a method that {@code expr} is used to invoke or to refer to
   * @param method a method or constructor declaration, or null
   * @param env the processing environment
   * @return the purity that the call can be assumed to have, or an empty set
   */
  public static EnumSet<PurityKind> functionalParameterCallPurity(
      AnnotationProvider annoProvider,
      @Nullable ExpressionTree expr,
      ExecutableElement invoked,
      @Nullable MethodTree method,
      ProcessingEnvironment env) {
    VariableElement parameter = effectivelyFinalParameter(expr, method);
    if (parameter == null) {
      return EnumSet.noneOf(PurityKind.class);
    }
    ExecutableElement parameterFunction = functionalMethodOfType(parameter.asType(), env);
    if (parameterFunction == null || !isSameOrOverrides(invoked, parameterFunction, env)) {
      return EnumSet.noneOf(PurityKind.class);
    }
    assert method != null
        : "@AssumeAssertion(nullness): effectivelyFinalParameter returns null if method is null";
    ExecutableElement methodElt = TreeUtils.elementFromDeclaration(method);
    assert methodElt != null
        : "@AssumeAssertion(nullness): method has been entered, since its parameter has an element";
    return functionalParameterPurity(
        annoProvider, methodElt, methodElt.getParameters().indexOf(parameter), env);
  }

  /**
   * Returns the purity that the argument passed to {@code method}'s parameter at {@code index} is
   * known to have, beyond the annotations on the functional method of the parameter's type. It is
   * empty if that parameter's type is not a functional interface.
   *
   * <p>A call reaches {@code method} through its own declaration or through any declaration that it
   * overrides, and each call checks its arguments against the declaration that it invokes. The
   * result is therefore the purity that {@code method} promises, less whatever any overridden
   * declaration does not guarantee; see {@link #guaranteedFunctionalArgumentPurity}. An overridden
   * declaration with no purity annotation guarantees nothing, nor does one whose parameter at
   * {@code index} is not a functional interface, such as a type variable.
   *
   * @param annoProvider the annotation provider
   * @param method a method or constructor
   * @param index the index of one of {@code method}'s formal parameters
   * @param env the processing environment
   * @return the purity that the argument at {@code index} is known to have
   */
  public static EnumSet<PurityKind> functionalParameterPurity(
      AnnotationProvider annoProvider,
      ExecutableElement method,
      int index,
      ProcessingEnvironment env) {
    ExecutableElement parameterFunction = parameterFunctionalMethod(method, index, env);
    if (parameterFunction == null) {
      return EnumSet.noneOf(PurityKind.class);
    }
    EnumSet<PurityKind> result = functionalParameterKinds(annoProvider, method, env);
    PurityUtils.addDeterminismOfVoidCall(result, parameterFunction.getReturnType());
    for (ExecutableElement overridden :
        ElementUtils.getOverriddenMethods(method, env.getTypeUtils())) {
      if (result.isEmpty()) {
        break;
      }
      result.retainAll(
          guaranteedFunctionalArgumentPurity(
              annoProvider, overridden, index, parameterFunction, env));
    }
    return result;
  }

  /**
   * Returns the purity that a call through {@code declaration} guarantees of the code that it
   * passes to the parameter at {@code index}, for an implementation whose parameter at that index
   * has the functional method {@code parameterFunction}. The call checks the argument against
   * {@code declaration}'s purity annotation, and the argument also has the purity that the
   * functional method of {@code declaration}'s parameter promises.
   *
   * <p>The result is empty if {@code declaration}'s parameter at {@code index} is not a functional
   * interface, or if {@code parameterFunction} does not override its functional method: then the
   * call checks nothing about the code that {@code parameterFunction} runs.
   *
   * @param annoProvider the annotation provider
   * @param declaration a method through which a call might reach an implementation
   * @param index the index of a formal parameter of {@code declaration}
   * @param parameterFunction the functional method of the implementation's parameter at {@code
   *     index}
   * @param env the processing environment
   * @return the purity that a call through {@code declaration} guarantees of the argument
   */
  private static EnumSet<PurityKind> guaranteedFunctionalArgumentPurity(
      AnnotationProvider annoProvider,
      ExecutableElement declaration,
      int index,
      ExecutableElement parameterFunction,
      ProcessingEnvironment env) {
    ExecutableElement declarationFunction = parameterFunctionalMethod(declaration, index, env);
    if (declarationFunction == null
        || !isSameOrOverrides(parameterFunction, declarationFunction, env)) {
      return EnumSet.noneOf(PurityKind.class);
    }
    EnumSet<PurityKind> result = functionalParameterKinds(annoProvider, declaration, env);
    result.addAll(PurityUtils.getPurityKinds(annoProvider, declarationFunction));
    PurityUtils.addDeterminismOfVoidCall(result, declarationFunction.getReturnType());
    return result;
  }

  /**
   * Returns the functional method of the type of {@code method}'s formal parameter at {@code
   * index}, or null if that parameter does not exist or does not hold code; see {@link
   * #functionalMethodOfType}. A varargs parameter's type is an array, which does not.
   *
   * @param method a method or constructor
   * @param index the index of a formal parameter
   * @param env the processing environment
   * @return the functional method of the parameter's type, or null
   */
  public static @Nullable ExecutableElement parameterFunctionalMethod(
      ExecutableElement method, int index, ProcessingEnvironment env) {
    List<? extends VariableElement> parameters = method.getParameters();
    if (index < 0 || index >= parameters.size()) {
      return null;
    }
    return functionalMethodOfType(parameters.get(index).asType(), env);
  }

  /**
   * Returns the functional method of {@code type}, the type of a parameter, or null if a parameter
   * of that type does not hold code.
   *
   * <p>A parameter holds code if its type is a functional interface (see {@link
   * #functionalInterfaceType}) and either the type or the interface that declares its functional
   * method is annotated with {@link FunctionalInterface}. An interface such as {@code Iterable},
   * {@code AutoCloseable}, or {@code Comparable} has a single abstract method, but a parameter of
   * that type holds an ordinary object, whose method the caller does not expect to be constrained.
   *
   * @param type the type of a parameter
   * @param env the processing environment
   * @return the functional method of {@code type}, or null
   */
  private static @Nullable ExecutableElement functionalMethodOfType(
      TypeMirror type, ProcessingEnvironment env) {
    TypeMirror functionalType = functionalInterfaceType(type, env);
    if (functionalType == null) {
      return null;
    }
    ExecutableElement function = TypesUtils.findFunction(functionalType, env);
    if (function.getEnclosingElement().getAnnotation(FunctionalInterface.class) != null) {
      return function;
    }
    TypeElement typeElement =
        functionalType.getKind() == TypeKind.DECLARED
            ? TypesUtils.getTypeElement(functionalType)
            : null;
    return typeElement != null && typeElement.getAnnotation(FunctionalInterface.class) != null
        ? function
        : null;
  }

  /**
   * Returns true if {@code method} is {@code other} or overrides it.
   *
   * @param method a method
   * @param other another method
   * @param env the processing environment
   * @return true if {@code method} is {@code other} or overrides it
   */
  public static boolean isSameOrOverrides(
      ExecutableElement method, ExecutableElement other, ProcessingEnvironment env) {
    return method.equals(other)
        || env.getElementUtils()
            .overrides(method, other, (TypeElement) method.getEnclosingElement());
  }

  /**
   * Returns the parameter that {@code expr} denotes, if {@code expr} is an effectively final formal
   * parameter of {@code method}; otherwise returns null.
   *
   * <p>The expression must be the parameter itself. A local variable that aliases it, a field that
   * holds it, or the result of a call does not qualify: only the parameter is known to hold the
   * value that the caller supplied. The parameter must be effectively final because a body that
   * reassigns it no longer holds that value.
   *
   * @param expr an expression, or null
   * @param method a method or constructor declaration, or null
   * @return the parameter that {@code expr} denotes, or null
   */
  private static @Nullable VariableElement effectivelyFinalParameter(
      @Nullable ExpressionTree expr, @Nullable MethodTree method) {
    if (expr == null
        || method == null
        || !(TreeUtils.withoutParens(expr) instanceof IdentifierTree id)) {
      return null;
    }
    Element element = TreeUtils.elementFromTree(id);
    if (element == null
        || element.getKind() != ElementKind.PARAMETER
        || !ElementUtils.isEffectivelyFinal(element)) {
      return null;
    }
    // Test membership in the parameter list rather than the enclosing element, because javac
    // gives a lambda's parameters the enclosing method as their enclosing element.  A lambda's
    // parameter is not checked at any call site.
    if (!isParameterOf(element, method)) {
      return null;
    }
    return (VariableElement) element;
  }

  /**
   * Returns true if {@code element} is one of {@code method}'s formal parameters.
   *
   * @param element an element
   * @param method a method or constructor declaration
   * @return true if {@code element} is a formal parameter of {@code method}
   */
  @SuppressWarnings("interning:not.interned") // Checking for exact object.
  private static boolean isParameterOf(Element element, MethodTree method) {
    for (VariableTree parameter : method.getParameters()) {
      if (TreeUtils.elementFromDeclaration(parameter) == element) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns {@code type}, or its upper bound if it is a type variable, if that is a functional
   * interface type; otherwise returns null. Use {@link TypesUtils#findFunction} on the result to
   * obtain the functional method.
   *
   * @param type a type
   * @param env the processing environment
   * @return the functional interface type that {@code type} denotes, or null
   */
  public static @Nullable TypeMirror functionalInterfaceType(
      TypeMirror type, ProcessingEnvironment env) {
    if (type.getKind() == TypeKind.TYPEVAR) {
      type = TypesUtils.upperBound(type);
    }
    if (type.getKind() != TypeKind.DECLARED && type.getKind() != TypeKind.INTERSECTION) {
      return null;
    }
    return TypesUtils.isFunctionalInterface(type, env) ? type : null;
  }

  /**
   * Result of the {@link PurityChecker}. Can be queried regarding whether a given tree was
   * side-effect-free, deterministic, or both; also gives reasons if the answer is "no".
   */
  public static class PurityResult {

    /** Creates a new PurityResult. */
    public PurityResult() {}

    /**
     * A reason that a method is impure: a tree, and a message key explaining what is wrong with it.
     *
     * @param tree the tree that makes the method impure. For the reason "call", it is a method
     *     invocation, an object creation, or a resource of a try-with-resources statement, whose
     *     {@code close()} method the statement implicitly calls.
     * @param msgId the message key for the reason that {@code tree} makes the method impure
     */
    public record ImpurityReason(Tree tree, String msgId) {}

    /** Reasons that the referenced method is not side-effect-free. */
    protected final @Modifiable @IteratorPolyMod List<ImpurityReason> notSEFreeReasons =
        new ArrayList<>(1);

    /** Reasons that the referenced method is not deterministic. */
    protected final @Modifiable @IteratorPolyMod List<ImpurityReason> notDetReasons =
        new ArrayList<>(1);

    /** Reasons that the referenced method is not side-effect-free and deterministic. */
    protected final @Modifiable @IteratorPolyMod List<ImpurityReason> notBothReasons =
        new ArrayList<>(1);

    /**
     * Contains the varieties of purity that the expression has. Starts out with the purities that a
     * method body can be analyzed for ({@link PurityKind#SIDE_EFFECT_FREE} and {@link
     * PurityKind#DETERMINISTIC}), and elements are removed from it as violations are found.
     */
    protected @Shrinkable @IteratorPolyMod EnumSet<PurityKind> kinds =
        EnumSet.of(PurityKind.SIDE_EFFECT_FREE, PurityKind.DETERMINISTIC);

    /**
     * Returns the kinds of purity that the method has.
     *
     * @return the kinds of purity that the method has
     */
    public EnumSet<PurityKind> getKinds() {
      return kinds;
    }

    /**
     * Returns true if the method is pure with respect to a given set of kinds.
     *
     * @param otherKinds the varieties of purity to check
     * @return true if the method is pure with respect to all the given kinds
     */
    public boolean isPure(EnumSet<PurityKind> otherKinds) {
      return kinds.containsAll(otherKinds);
    }

    /**
     * Returns the reasons why the method is not side-effect-free.
     *
     * @return the reasons why the method is not side-effect-free
     */
    public List<ImpurityReason> getNotSEFreeReasons() {
      return notSEFreeReasons;
    }

    /**
     * Adds a reason why the method is not side-effect-free.
     *
     * @param t a tree
     * @param msgId why the tree is not side-effect-free
     */
    public void addNotSEFreeReason(Tree t, String msgId) {
      notSEFreeReasons.add(new ImpurityReason(t, msgId));
      kinds.remove(PurityKind.SIDE_EFFECT_FREE);
    }

    /**
     * Returns the reasons why the method is not deterministic.
     *
     * @return the reasons why the method is not deterministic
     */
    public List<ImpurityReason> getNotDetReasons() {
      return notDetReasons;
    }

    /**
     * Adds a reason why the method is not deterministic.
     *
     * @param t a tree
     * @param msgId why the tree is not deterministic
     */
    public void addNotDetReason(Tree t, String msgId) {
      notDetReasons.add(new ImpurityReason(t, msgId));
      kinds.remove(PurityKind.DETERMINISTIC);
    }

    /**
     * Returns the reasons why the method is not both side-effect-free and deterministic.
     *
     * @return the reasons why the method is not both side-effect-free and deterministic
     */
    public List<ImpurityReason> getNotBothReasons() {
      return notBothReasons;
    }

    /**
     * Adds a reason why the method is not both side-effect-free and deterministic.
     *
     * @param t a tree
     * @param msgId why the tree is not deterministic and side-effect-free
     */
    public void addNotBothReason(Tree t, String msgId) {
      notBothReasons.add(new ImpurityReason(t, msgId));
      kinds.remove(PurityKind.DETERMINISTIC);
      kinds.remove(PurityKind.SIDE_EFFECT_FREE);
    }

    @Override
    public String toString() {
      return String.join(
          System.lineSeparator(),
          "PurityResult{",
          "  notSEF: " + notSEFreeReasons,
          "  notDet: " + notDetReasons,
          "  notBoth: " + notBothReasons,
          "}");
    }
  }

  // TODO: It would be possible to improve efficiency by visiting fewer nodes.  This would require
  // overriding more visit* methods.  I'm not sure whether such an optimization would be worth it.

  /**
   * Helper class to keep {@link PurityChecker}'s interface clean.
   *
   * <p>The scanner is run on statements and on the class members that contain code that runs during
   * construction (a field declaration or an initializer block). It is not run on a class or method
   * declaration.
   */
  protected static class PurityCheckerHelper extends TreePathScanner<Void, Void> {

    /** The purity result. */
    PurityResult purityResult = new PurityResult();

    /** The annotation provider (typically an AnnotatedTypeFactory). */
    protected final AnnotationProvider annoProvider;

    /** The method declaration that lexically encloses the checked statement, or null if none. */
    private final @Nullable MethodTree enclosingMethod;

    /** The processing environment; non-null if {@link #enclosingMethod} is non-null. */
    private final @Nullable ProcessingEnvironment env;

    /**
     * True if all methods should be assumed to be @SideEffectFree, for the purposes of
     * org.checkerframework.dataflow analysis.
     */
    private final boolean assumeSideEffectFree;

    /**
     * True if all methods should be assumed to be @Deterministic, for the purposes of
     * org.checkerframework.dataflow analysis.
     */
    private final boolean assumeDeterministic;

    /**
     * True if all getter methods should be assumed to be @SideEffectFree and @Deterministic, for
     * the purposes of org.checkerframework.dataflow analysis.
     */
    private final boolean assumePureGetters;

    /**
     * Creates a PurityCheckerHelper.
     *
     * @param annoProvider the annotation provider
     * @param enclosingMethod the method declaration that lexically encloses the checked statement,
     *     or null if none does
     * @param env the processing environment; must be non-null if {@code enclosingMethod} is
     * @param assumeSideEffectFree true if all methods should be assumed to be @SideEffectFree
     * @param assumeDeterministic true if all methods should be assumed to be @Deterministic
     * @param assumePureGetters true if getter methods should be assumed to be @Pure
     */
    public PurityCheckerHelper(
        AnnotationProvider annoProvider,
        @Nullable MethodTree enclosingMethod,
        @Nullable ProcessingEnvironment env,
        boolean assumeSideEffectFree,
        boolean assumeDeterministic,
        boolean assumePureGetters) {
      this.annoProvider = annoProvider;
      this.enclosingMethod = enclosingMethod;
      this.env = env;
      this.assumeSideEffectFree = assumeSideEffectFree;
      this.assumeDeterministic = assumeDeterministic;
      this.assumePureGetters = assumePureGetters;
    }

    /**
     * Returns the purity that a call of {@code invoked} on {@code receiver} can be assumed to have
     * beyond {@code invoked}'s own annotations: if the call invokes the functional method of an
     * effectively final functional-interface parameter of the method being checked, the purity that
     * every call to the method required of the argument; otherwise, an empty set.
     *
     * @param receiver the receiver of a method call, or null if the call has no explicit receiver
     * @param invoked the invoked method
     * @return the purity that a call to a functional-interface parameter of the enclosing method
     *     can be assumed to have, or an empty set
     */
    private EnumSet<PurityKind> functionalParameterCallPurity(
        @Nullable ExpressionTree receiver, ExecutableElement invoked) {
      ProcessingEnvironment env = this.env;
      if (env == null) {
        // There is no enclosing method.
        return EnumSet.noneOf(PurityKind.class);
      }
      return PurityChecker.functionalParameterCallPurity(
          annoProvider, receiver, invoked, enclosingMethod, env);
    }

    @Override
    public Void visitCatch(CatchTree tree, Void ignore) {
      purityResult.addNotDetReason(tree, "catch");
      return super.visitCatch(tree, ignore);
    }

    /**
     * A try-with-resources statement calls the {@code close()} method of each of its resources.
     * That call does not appear in the source code, so {@link #visitMethodInvocation} does not
     * check it. As for an explicit call, if the resource is a functional-interface parameter of the
     * method being checked, then every caller of the method was required to supply code with the
     * purity that the method promises; see {@link #functionalParameterCallPurity}.
     *
     * @param tree a try statement
     * @param ignore an unused parameter
     * @return null
     */
    @Override
    public Void visitTry(TryTree tree, Void ignore) {
      for (Tree resource : tree.getResources()) {
        checkCallPurity(resource, closePurityKinds(resource));
      }
      return super.visitTry(tree, ignore);
    }

    /**
     * Returns the purity that the implicit call to {@code close()} on the given resource is known
     * or assumed to have.
     *
     * <p>If the resource's type inherits {@code close()} from multiple unrelated interfaces, as an
     * intersection type can, then the method that runs overrides each of those declarations. So it
     * has every kind of purity that any of them has.
     *
     * @param resource a resource of a try-with-resources statement
     * @return the purity of the call that closes {@code resource}
     */
    private EnumSet<PurityKind> closePurityKinds(Tree resource) {
      EnumSet<PurityKind> result = EnumSet.noneOf(PurityKind.class);
      if (assumeSideEffectFree) {
        result.add(PurityKind.SIDE_EFFECT_FREE);
      }
      if (assumeDeterministic) {
        result.add(PurityKind.DETERMINISTIC);
      }
      // If `env` is null, the `close()` method cannot be determined.
      if (env != null) {
        for (ExecutableElement closeMethod :
            ElementUtils.mostSpecificNoArgumentMethods(TreeUtils.typeOf(resource), "close", env)) {
          result.addAll(PurityUtils.getPurityKinds(annoProvider, closeMethod));
          if (resource instanceof ExpressionTree resourceExpr) {
            result.addAll(functionalParameterCallPurity(resourceExpr, closeMethod));
          }
        }
      }
      if (result.contains(PurityKind.SIDE_EFFECT_FREE)) {
        // `close()` returns void; see `PurityUtils.addDeterminismOfVoidCall()`.
        result.add(PurityKind.DETERMINISTIC);
      }
      return result;
    }

    /**
     * Records a reason in the purity result if a call is not both side-effect-free and
     * deterministic.
     *
     * @param tree the tree that makes the call: a method invocation, or a resource of a
     *     try-with-resources statement
     * @param callPurityKinds the purity of the call
     */
    private void checkCallPurity(Tree tree, EnumSet<PurityKind> callPurityKinds) {
      boolean seFree = callPurityKinds.contains(PurityKind.SIDE_EFFECT_FREE);
      boolean det = callPurityKinds.contains(PurityKind.DETERMINISTIC);
      if (!det && !seFree) {
        purityResult.addNotBothReason(tree, "call");
      } else if (!det) {
        purityResult.addNotDetReason(tree, "call");
      } else if (!seFree) {
        purityResult.addNotSEFreeReason(tree, "call");
      }
    }

    /**
     * Evaluating a lambda expression creates an object; it does not run the lambda's body.
     *
     * <p>Creating an object is not deterministic, just as a {@code new} expression is not; see
     * {@link #visitNewClass}.
     *
     * <p>The body's effects occur where the lambda's functional method is invoked, and that
     * invocation is checked like any other method call. Therefore, do not scan the body. The body
     * is checked elsewhere, against the purity annotations on the functional method that the lambda
     * implements; see {@code BaseTypeVisitor#checkLambdaPurity}.
     *
     * @param tree a lambda expression
     * @param ignore an unused parameter
     * @return null
     */
    @Override
    public Void visitLambdaExpression(LambdaExpressionTree tree, Void ignore) {
      purityResult.addNotDetReason(tree, "object.creation");
      return null;
    }

    /**
     * Evaluating a method reference creates an object; it does not run the referenced method.
     *
     * <p>Creating an object is not deterministic, just as a {@code new} expression is not; see
     * {@link #visitNewClass}. JLS 15.13.3 leaves it unspecified whether two evaluations of the same
     * method reference produce the same object.
     *
     * <p>The referenced method's effects occur where the functional method is invoked, and that
     * invocation is checked like any other method call.
     *
     * <p>Do scan the children. The qualifier expression of {@code EXPR::m} is evaluated where the
     * method reference appears, unlike the body of a lambda.
     *
     * @param tree a method reference
     * @param ignore an unused parameter
     * @return null
     */
    @Override
    public Void visitMemberReference(MemberReferenceTree tree, Void ignore) {
      purityResult.addNotDetReason(tree, "object.creation");
      return super.visitMemberReference(tree, ignore);
    }

    /**
     * Declaring a local or anonymous class has no side effect. The class's methods are checked
     * against their own purity annotations, like the methods of any other class.
     *
     * <p>Do scan the class's non-method members. Attributing a field initializer or an initializer
     * block to the method that contains the class declaration is conservative: the effect is
     * reported even if the class is never instantiated.
     *
     * @param tree a class declaration
     * @param ignore an unused parameter
     * @return null
     */
    @Override
    public Void visitClass(ClassTree tree, Void ignore) {
      for (Tree member : tree.getMembers()) {
        if (!(member instanceof MethodTree)) {
          scan(member, ignore);
        }
      }
      return null;
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree tree, Void ignore) {
      ExecutableElement elt = TreeUtils.elementFromUse(tree);
      EnumSet<PurityKind> callPurityKinds = PurityUtils.getPurityKinds(annoProvider, elt);
      callPurityKinds.addAll(functionalParameterCallPurity(TreeUtils.getReceiverTree(tree), elt));
      boolean pureGetter = assumePureGetters && ElementUtils.isGetter(elt);
      if (assumeSideEffectFree || pureGetter) {
        callPurityKinds.add(PurityKind.SIDE_EFFECT_FREE);
      }
      if (assumeDeterministic || pureGetter) {
        callPurityKinds.add(PurityKind.DETERMINISTIC);
      }
      // The element of a `this()` or `super()` call returns void, too.
      PurityUtils.addDeterminismOfVoidCall(callPurityKinds, elt.getReturnType());
      checkCallPurity(tree, callPurityKinds);
      return super.visitMethodInvocation(tree, ignore);
    }

    @Override
    public Void visitNewClass(NewClassTree tree, Void ignore) {
      // Ordinarily, "new MyClass()" is forbidden.  It is permitted, however, when it is the
      // expression in "throw EXPR;".  (In the future, more expressions could be permitted.)
      //
      // The expression in "throw EXPR;" is allowed to be non-@Deterministic, so long as it is
      // not within a catch block that could catch an exception that the statement throws.
      // For example, EXPR can be object creation (a "new" expression) or can call a
      // non-deterministic method.
      //
      // Coarse rule (currently implemented):
      //  * permit only "throw new SomeExpression(args)", where the constructor is
      //    @SideEffectFree and the args are pure, and forbid all enclosing try statements
      //    that have a catch clause.
      // More precise rule:
      //  * permit other non-deterministic expressions within throw (at which time move this
      //    logic to visitThrow()).
      //  * the only bad try statements are those with a catch block that is:
      //     * unchecked exceptions
      //        * checked = Exception or lower, but excluding RuntimeException and its
      //          subclasses
      //     * super- or sub-classes of the type of _expr_
      //        * if _expr_ is exactly "new SomeException", this can be changed to just
      //          "superclasses of SomeException".
      //     * super- or sub-classes of exceptions declared to be thrown by any component of
      //       _expr_.
      //     * need to check every containing try statement, not just the nearest enclosing
      //       one.

      // Object creation is usually prohibited, but permit "throw new SomeException();" if it
      // is not contained within any try statement that has a catch clause.  (There is no need
      // to check the latter condition, because the Purity Checker forbids all catch
      // statements.)
      Tree parent = getCurrentPath().getParentPath().getLeaf();
      boolean okThrowDeterministic = parent instanceof ThrowTree;

      ExecutableElement ctorElement = TreeUtils.elementFromUse(tree);
      boolean deterministic =
          assumeDeterministic
              || okThrowDeterministic
              // No need to check assumePureGetters because a constructor is never a
              // getter.
              || PurityUtils.isDeterministic(annoProvider, ctorElement);
      boolean sideEffectFree =
          assumeSideEffectFree || PurityUtils.isSideEffectFree(annoProvider, ctorElement);
      // This does not use "addNotBothReason" because the reasons are different:  one is
      // because the constructor is called at all, and the other is because the constructor is
      // not side-effect-free.
      if (!deterministic) {
        purityResult.addNotDetReason(tree, "object.creation");
      }
      if (!sideEffectFree) {
        purityResult.addNotSEFreeReason(tree, "call");
      }

      // TODO: if okThrowDeterministic, permit arguments to the newClass to be
      // non-deterministic (don't add those to purityResult), but still don't permit them to
      // have side effects.  This should probably wait until a rewrite of the Purity Checker.
      return super.visitNewClass(tree, ignore);
    }

    @Override
    public Void visitAssignment(AssignmentTree tree, Void ignore) {
      ExpressionTree variable = tree.getVariable();
      assignmentCheck(variable);
      return super.visitAssignment(tree, ignore);
    }

    @Override
    public Void visitUnary(UnaryTree tree, Void ignore) {
      switch (tree.getKind()) {
        case POSTFIX_DECREMENT, POSTFIX_INCREMENT, PREFIX_DECREMENT, PREFIX_INCREMENT -> {
          ExpressionTree expression = tree.getExpression();
          assignmentCheck(expression);
        }
        default -> {
          // Nothing to do
        }
      }
      return super.visitUnary(tree, ignore);
    }

    /**
     * Checks whether {@code variable} is permitted on the left-hand side of an assignment, and
     * records a reason in the purity result if it is not.
     *
     * @param variable the lhs to check
     */
    protected void assignmentCheck(ExpressionTree variable) {
      variable = TreeUtils.withoutParens(variable);
      VariableElement fieldElt = TreeUtils.asFieldAccess(variable);
      if (fieldElt != null
          // A static field is visible to other code even while an object is being constructed,
          // so assigning one is a side effect wherever the assignment appears.
          && !ElementUtils.isStatic(fieldElt)
          && isFieldInCurrentClass(fieldElt)
          && inConstructorOrInstanceInitializer()) {
        // assigning an instance field in a constructor or an instance initializer
        // TODO: add a check for ArrayAccessTree too.
        return;
      }
      if (TreeUtils.isFieldAccess(variable)) {
        // lhs is a field access
        purityResult.addNotBothReason(variable, "assign.field");
      } else if (variable instanceof ArrayAccessTree) {
        // lhs is array access
        purityResult.addNotBothReason(variable, "assign.array");
      } else {
        // lhs is a local variable
        assert isLocalVariable(variable);
      }
    }

    /**
     * Returns true if the current path is in a constructor, or in an instance initializer (an
     * instance initializer block, or the initializer of a non-static field) of the class that
     * immediately encloses it, and is not within a lambda expression. Such code runs while the
     * object is being constructed, before the object is visible to other code.
     *
     * <p>{@link #assignmentCheck} permits such code to assign to a field of its own class, because
     * the object is not yet visible to other code. That reasoning does not extend to a lambda that
     * the code creates: the lambda's body might run long after construction has finished, when the
     * object is visible. Nor does it extend to a static initializer block or the initializer of a
     * static field, which run at class initialization rather than during construction.
     *
     * <p>This differs from {@link TreePathUtil#inConstructor} for code in a local or anonymous
     * class: an initializer of such a class runs when the class is instantiated, so what matters is
     * the class member that encloses the code, not the method that encloses the class declaration.
     *
     * @return true if the current path is in a constructor or an instance initializer, and within
     *     no lambda expression
     */
    private boolean inConstructorOrInstanceInitializer() {
      // The search stops at the innermost enclosing class, because a method or lambda outside
      // that class does not contain the current path's code:  the code of a field initializer
      // or initializer block runs when the class is instantiated or initialized.
      Tree child = null;
      for (TreePath path = getCurrentPath(); path != null; path = path.getParentPath()) {
        Tree leaf = path.getLeaf();
        if (leaf instanceof MethodTree methodTree) {
          return TreeUtils.isConstructor(methodTree);
        } else if (leaf instanceof LambdaExpressionTree) {
          return false;
        } else if (leaf instanceof ClassTree) {
          // No method or lambda intervenes between the class and the code, so `child` is the
          // member of the class that contains the code:  an initializer block or a field
          // declaration.
          if (child instanceof BlockTree blockTree) {
            return !blockTree.isStatic();
          } else if (child instanceof VariableTree variableTree) {
            VariableElement fieldElt = TreeUtils.elementFromDeclaration(variableTree);
            // A field of an interface is implicitly static, so consult the element rather than
            // the modifiers of the declaration.
            return fieldElt != null && !ElementUtils.isStatic(fieldElt);
          } else {
            return false;
          }
        }
        child = leaf;
      }
      // The scan started outside any class declaration, so the code is not in a constructor or an
      // instance initializer.
      return false;
    }

    /**
     * Returns true if the given field is defined by the current class.
     *
     * @param fieldElt a field
     * @return true if the given field is defined by the current class
     */
    private boolean isFieldInCurrentClass(VariableElement fieldElt) {
      ClassTree currentTypeTree = TreePathUtil.enclosingClass(getCurrentPath());
      assert currentTypeTree != null : "@AssumeAssertion(nullness)";
      TypeElement currentType = TreeUtils.elementFromDeclaration(currentTypeTree);
      assert currentType != null : "@AssumeAssertion(nullness)";
      TypeElement definesField = ElementUtils.enclosingTypeElement(fieldElt);
      assert definesField != null : "@AssumeAssertion(nullness)";
      return currentType.equals(definesField);
    }

    /**
     * Returns true if the argument is a local variable.
     *
     * @param variable the tree to check
     * @return true if the argument is a local variable
     */
    protected boolean isLocalVariable(ExpressionTree variable) {
      return variable instanceof IdentifierTree && !TreeUtils.isFieldAccess(variable);
    }

    @Override
    public Void visitCompoundAssignment(CompoundAssignmentTree tree, Void ignore) {
      ExpressionTree variable = tree.getVariable();
      assignmentCheck(variable);
      return super.visitCompoundAssignment(tree, ignore);
    }
  }
}
