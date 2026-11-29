package org.checkerframework.framework.util.typeinference8;

import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.UnionType;
import javax.lang.model.type.WildcardType;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.source.SourceChecker;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedPrimitiveType;
import org.checkerframework.framework.util.typeinference8.bound.BoundSet;
import org.checkerframework.framework.util.typeinference8.bound.CaptureBound;
import org.checkerframework.framework.util.typeinference8.constraint.CheckedExceptionConstraint;
import org.checkerframework.framework.util.typeinference8.constraint.Constraint.Kind;
import org.checkerframework.framework.util.typeinference8.constraint.ConstraintSet;
import org.checkerframework.framework.util.typeinference8.constraint.Expression;
import org.checkerframework.framework.util.typeinference8.constraint.LambdaBodyConstraint;
import org.checkerframework.framework.util.typeinference8.constraint.TypeConstraint;
import org.checkerframework.framework.util.typeinference8.constraint.Typing;
import org.checkerframework.framework.util.typeinference8.types.AbstractExecutableType;
import org.checkerframework.framework.util.typeinference8.types.AbstractInvocationType;
import org.checkerframework.framework.util.typeinference8.types.AbstractType;
import org.checkerframework.framework.util.typeinference8.types.CompileTimeDeclarationType;
import org.checkerframework.framework.util.typeinference8.types.InferenceType;
import org.checkerframework.framework.util.typeinference8.types.ProperType;
import org.checkerframework.framework.util.typeinference8.types.UseOfVariable;
import org.checkerframework.framework.util.typeinference8.types.Variable;
import org.checkerframework.framework.util.typeinference8.util.FalseBoundException;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext;
import org.checkerframework.framework.util.typeinference8.util.Resolution;
import org.checkerframework.framework.util.typeinference8.util.Theta;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.SwitchExpressionScanner;
import org.checkerframework.javacutil.SwitchExpressionScanner.FunctionalSwitchExpressionScanner;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * Performs invocation type inference as described in <a
 * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.5.2">JLS Section
 * 18.5.2</a>. The main entry point is {@link InvocationTypeInference#infer(ExpressionTree,
 * AnnotatedExecutableType)}.
 *
 * <p>Invocation type inference is the process by which method type arguments are inferred for a
 * given method invocation. An overview of the process is given below.
 *
 * <p>1. Inference creates an inference variable for each method type argument for a given method
 * invocation. Each inference variable can have zero or more upper, lower, and equal bounds. The
 * bounds of an inference variable are initially the bounds on the type argument. More bounds might
 * be inferred in later steps.
 *
 * <p>Bounds are between an inference variable and an abstract type. {@link AbstractType}s are
 * type-like structures that might include inference variables. Abstract types might also be an
 * inference variable or a type without any inference variables, which is also known as a proper
 * type.
 *
 * <p>An inference variable is represented by a {@link Variable} object which holds bounds for the
 * inference variable, in a {@link
 * org.checkerframework.framework.util.typeinference8.types.VariableBounds} object. Additional
 * inference variables might be created in later steps if any subexpression of the method invocation
 * requires type inference.
 *
 * <p>2. Next, inference creates constraints between the arguments to the method invocation and its
 * formal parameters. Also, for non-void methods, a constraint between the declared return type and
 * the "target type" of the method invocation is created. "Target types" are defined in <a
 * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-5.html">JLS Chapter 5</a>. For
 * example, the target type of a method invocation assigned to a variable is the type of the
 * variable.
 *
 * <p>Constraints are represented by {@link TypeConstraint} objects and are between abstract types
 * (see {@link AbstractType}) and either expressions (see {@link Expression}) or other abstract
 * types. A constraint might also be an abstract type that might be thrown by the method invocation
 * (see {@link CheckedExceptionConstraint}). Groups of constraints are stored in {@link
 * ConstraintSet}s.
 *
 * <p>3. Next, these constraints are "reduced", producing bounds on the inference variables.
 * Reduction depends on the kind of constraint and is defined in <a
 * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.2">JLS section
 * 18.2</a>. In this code base, constraints are reduced via {@link
 * ConstraintSet#reduce(Java8InferenceContext)}.
 *
 * <p>4. The inference variables' bounds are then "incorporated", which produces more bounds and/or
 * constraints that must then be "reduced" or "incorporated". Incorporation and reduction continue
 * until no new bounds or constraints are produced. Bounds are incorporated via {@link
 * BoundSet#incorporateToFixedPoint(BoundSet)}. Incorporation is defined in <a
 * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.3">JLS section
 * 18.3</a>.
 *
 * <p>5. Finally, a type for each inference variable is computed by "resolving" the bounds.
 * Variables are resolved via {@link Resolution#resolve(Collection, BoundSet,
 * Java8InferenceContext)}. Resolution is defined in the <a
 * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.4">JLS section
 * 18.4</a>.
 *
 * <p>An object of this class stores information about some particular invocation that requires
 * inference.
 */
public class InvocationTypeInference {

  /** Checker used to issue errors/warnings. */
  protected final SourceChecker checker;

  /** Stores information about the current inference problem being solved. */
  protected final Java8InferenceContext context;

  /** Tree for which type arguments are being inferred. */
  protected final Tree inferenceExpression;

  /**
   * If false, the target type of {@link #inferenceExpression} is not used: inference is performed
   * as if the invocation were not a poly expression. See {@link
   * DefaultTypeArgumentInference#inferTypeArgs}.
   */
  protected final boolean useTargetType;

  /**
   * The types that this inference problem recorded on the type factory for implicitly typed lambda
   * parameters. Empty until {@link #recordLambdaParameterTypes} is called.
   *
   * @see #recordLambdaParameterTypes()
   */
  private final Map<VariableElement, AnnotatedTypeMirror> recordedLambdaParameterTypes =
      new HashMap<>();

  /**
   * Creates an inference problem that uses the target type of the expression.
   *
   * @param factory the annotated type factory to use
   * @param pathToExpression path to the expression for which inference is performed
   */
  public InvocationTypeInference(AnnotatedTypeFactory factory, TreePath pathToExpression) {
    this(factory, pathToExpression, true);
  }

  /**
   * Creates an inference problem.
   *
   * @param factory the annotated type factory to use
   * @param pathToExpression path to the expression for which inference is performed
   * @param useTargetType if false, ignore the target type of the expression for which inference is
   *     performed
   */
  @SuppressWarnings({
    "nullness:argument", // Java8InferenceContext doesn't use "this" during construction
    "nullness:assignment", // Java8InferenceContext doesn't use "this" during construction
    "this-escape"
  })
  public InvocationTypeInference(
      AnnotatedTypeFactory factory, TreePath pathToExpression, boolean useTargetType) {
    this.checker = factory.getChecker();
    this.context = new Java8InferenceContext(factory, pathToExpression, this);
    this.inferenceExpression = pathToExpression.getLeaf();
    this.useTargetType = useTargetType;
  }

  /**
   * Returns the tree for which type arguments are being inferred.
   *
   * @return the tree for which type arguments are being inferred
   */
  public Tree getInferenceExpression() {
    return inferenceExpression;
  }

  /**
   * Returns the types that this inference problem recorded on the type factory, via {@link
   * AnnotatedTypeFactory#recordLambdaParameterType}, for implicitly typed lambda parameters. The
   * map is empty until {@link #recordLambdaParameterTypes} is called.
   *
   * @return a map from each implicitly typed lambda parameter whose type this inference problem
   *     recorded to that type
   */
  public Map<VariableElement, AnnotatedTypeMirror> getRecordedLambdaParameterTypes() {
    return Collections.unmodifiableMap(recordedLambdaParameterTypes);
  }

  /**
   * If {@code param} is an implicitly typed lambda parameter whose type this inference problem has
   * already determined, returns that type. Otherwise, returns null.
   *
   * @param param an element that might be an implicitly typed lambda parameter
   * @return the type of {@code param}, or null if this inference problem cannot supply it
   */
  public @Nullable AnnotatedTypeMirror getLambdaParameterType(VariableElement param) {
    Java8InferenceContext.LambdaParamTarget target = context.lambdaParamTargets.get(param);
    if (target == null) {
      return null;
    }
    AbstractType lambdaTarget = target.lambdaTargetType().applyInstantiations();
    // getFunctionTypeParameterTypes() returns null if lambdaTarget is not a functional interface,
    // which is the case while it is still just an inference variable.  It applies
    // AbstractType.makeGround(), the non-wildcard parameterization of JLS 9.9 that JLS 15.27.3
    // prescribes for an implicitly typed lambda; only implicitly typed lambdas are recorded in
    // lambdaParamTargets, so that is the correct rule.
    List<AbstractType> paramTypes = lambdaTarget.getFunctionTypeParameterTypes();
    if (paramTypes == null || target.index() >= paramTypes.size()) {
      return null;
    }
    AbstractType paramType = paramTypes.get(target.index()).applyInstantiations();
    if (!paramType.isProper()) {
      return null;
    }
    // AbstractType.isProper() only means "contains no inference variable of this problem".  The
    // target type is derived from the lambda's context, which may include a method type variable
    // belonging to a different, unfinished inference -- for example when the lambda is an argument
    // of a call whose receiver is a generic invocation that is itself under inference and so was
    // typed without substituting its type arguments.  Such a type variable is not this problem's
    // to instantiate, so this problem has not determined the parameter's type.  Returning it would
    // let the type variable escape as a lambda parameter's type, which later fails in
    // AnnotatedTypes.asMemberOf.
    if (containsMethodTypeVariable(paramType.getJavaType())) {
      return null;
    }
    // Copy, because AbstractType.getAnnotatedType() returns a type that inference itself uses: it
    // is a component of the memoized AbstractType.functionType, and the caller is permitted to
    // side-effect the type that this method returns.
    return paramType.getAnnotatedType().deepCopy();
  }

  /**
   * Returns true if {@code type} contains a type variable that is declared by a method or
   * constructor, rather than by a class or interface.
   *
   * <p>Bounds of a type variable are not searched: a type variable is judged only by its own
   * declaration, so that an F-bounded type variable does not cause infinite recursion.
   *
   * @param type a type
   * @return true if {@code type} contains a type variable declared by a method or constructor
   */
  private static boolean containsMethodTypeVariable(TypeMirror type) {
    return switch (type.getKind()) {
      case TYPEVAR ->
          ((TypeVariable) type).asElement().getEnclosingElement() instanceof ExecutableElement;
      case DECLARED -> {
        DeclaredType declared = (DeclaredType) type;
        // The enclosing type carries type arguments of its own: in `Outer<T>.Inner`, `T` appears
        // only there.  It is a NoType, whose kind falls through to false below, when there is no
        // enclosing type.
        yield anyContainsMethodTypeVariable(declared.getTypeArguments())
            || containsMethodTypeVariable(declared.getEnclosingType());
      }
      case ARRAY -> containsMethodTypeVariable(((ArrayType) type).getComponentType());
      case WILDCARD -> {
        WildcardType wildcard = (WildcardType) type;
        yield (wildcard.getExtendsBound() != null
                && containsMethodTypeVariable(wildcard.getExtendsBound()))
            || (wildcard.getSuperBound() != null
                && containsMethodTypeVariable(wildcard.getSuperBound()));
      }
      case INTERSECTION -> anyContainsMethodTypeVariable(((IntersectionType) type).getBounds());
      case UNION -> anyContainsMethodTypeVariable(((UnionType) type).getAlternatives());
      default -> false;
    };
  }

  /**
   * Returns true if any of {@code types} contains a type variable that is declared by a method or
   * constructor.
   *
   * @param types some types
   * @return true if any of {@code types} contains a type variable declared by a method or
   *     constructor
   */
  private static boolean anyContainsMethodTypeVariable(List<? extends TypeMirror> types) {
    return types.stream().anyMatch(InvocationTypeInference::containsMethodTypeVariable);
  }

  /**
   * Performs invocation type inference on {@code invocation}. See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.5.2">JLS
   * 18.5.2</a>.
   *
   * <p>This method does not record the types of implicitly typed lambda parameters; the caller
   * calls {@link #recordLambdaParameterTypes()} if it uses the result.
   *
   * @param invocation invocation which needs inference
   * @param executableType type of the method invocation
   * @return the result of inference
   * @throws FalseBoundException if inference fails because of the Java types
   */
  public InferenceResult infer(ExpressionTree invocation, AnnotatedExecutableType executableType)
      throws FalseBoundException {
    ExecutableType e = executableType.getUnderlyingType();
    AbstractExecutableType inferenceExecutableType =
        new AbstractInvocationType(executableType, e, invocation, context);
    Tree contextTree = TreePathUtil.getContextForPolyExpression(context.getPathToExpression());
    ProperType target = context.inferenceTypeFactory.getTargetType(contextTree);
    boolean isPolyExpression = TreeUtils.isPolyExpression(invocation);
    // If false, the target type comes from AnnotatedTypeFactory#getDummyAssignedTo.
    boolean targetFromContext = contextTree != null;
    List<? extends ExpressionTree> args;
    if (invocation instanceof MethodInvocationTree mit) {
      args = mit.getArguments();
    } else {
      args = ((NewClassTree) invocation).getArguments();
    }

    Theta map =
        context.inferenceTypeFactory.createThetaForInvocation(
            invocation, inferenceExecutableType, context);
    BoundSet b2 = createB2(invocation, inferenceExecutableType, args, map);
    BoundSet b3;
    // True if inference creates constraints against a target type from the context, and inference
    // has not already failed before it creates them.
    boolean targetTypeConstraintsBeforeFailure = false;
    if (target != null && isPolyExpression && useTargetType) {
      // Check b2 before createB3, which might add bounds to it.
      targetTypeConstraintsBeforeFailure = targetFromContext && !b2.annoInferenceFailed;
      b3 = createB3(b2, invocation, inferenceExecutableType, target, map);
    } else {
      b3 = b2;
    }
    ConstraintSet c = createC(invocation, inferenceExecutableType, args, map);

    BoundSet b4 = getB4(b3, c);
    b4.resolve();
    // Unchecked conversion that is necessary to reduce a constraint that no argument constraint
    // gave rise to, such as one derived during incorporation or resolution, is necessary to infer
    // `invocation` itself.  javac likewise erases the return type of `invocation` if solving its
    // inference context needs unchecked conversion.
    b4.recordUncheckedConversionFor(invocation);
    // True if inference ignored the target type, succeeded, and inferred a type for `invocation`
    // that is assignable to the target type according to its Java type but not its qualifiers.
    boolean qualifiersIncompatibleWithTarget = false;
    if (target != null
        && isPolyExpression
        && !useTargetType
        && targetFromContext
        && !b4.annoInferenceFailed) {
      AbstractType returnType = inferenceExecutableType.getReturnType(map).applyInstantiations();
      if (context.needUncheckedConversion.contains(invocation)) {
        // AnnotatedTypeFactory#methodFromUse erases the return type in this case.
        returnType = returnType.getErased();
      }
      if (returnType.isProper()) {
        ProperType properReturnType = (ProperType) returnType;
        ProperType assignedTo = target.boxType();
        if (target.getTypeKind().isPrimitive()
            && TypesUtils.isBoxedPrimitive(properReturnType.getJavaType())) {
          // Assignment to a primitive target unboxes and then may widen (JLS 5.2), as in
          // `long x = f(i)` where `f` returns `Integer`.  `Integer` is not assignable to `Long`,
          // the boxed target, so compare the unboxed return type to the primitive target instead.
          AnnotatedPrimitiveType unboxed =
              context.typeFactory.getUnboxedType(
                  (AnnotatedDeclaredType) properReturnType.getAnnotatedType());
          properReturnType =
              (ProperType) properReturnType.create(unboxed, properReturnType.ignoreAnnotations);
          assignedTo = target;
        }
        qualifiersIncompatibleWithTarget =
            properReturnType.isAssignable(assignedTo) == ConstraintSet.TRUE_ANNO_FAIL;
      }
    }
    return new InferenceResult(
        b4.getInstantiatedVariables(),
        new LinkedHashSet<>(context.needUncheckedConversion),
        b4.annoInferenceFailed,
        targetTypeConstraintsBeforeFailure,
        qualifiersIncompatibleWithTarget,
        false,
        b4.errorMsg);
  }

  /**
   * Records, on the type factory and in {@link #recordedLambdaParameterTypes}, the type of every
   * implicitly typed lambda parameter that this inference problem determined.
   *
   * <p>Call this only after {@link #infer(ExpressionTree, AnnotatedExecutableType)}, so that the
   * recorded types are final, and only if the result of this inference problem is used.
   */
  public void recordLambdaParameterTypes() {
    for (VariableElement param : context.lambdaParamTargets.keySet()) {
      AnnotatedTypeMirror type = getLambdaParameterType(param);
      if (type == null) {
        continue;
      }

      // `param.asType()` is the type of the lambda parameter according to javac. If `typ` is not a
      // subtype of it, then don't record it because it is imprecise.
      if (!TypesUtils.isErasedSubtype(
          type.getUnderlyingType(), param.asType(), context.typeFactory.types)) {
        continue;
      }
      context.typeFactory.recordLambdaParameterType(param, type);
      recordedLambdaParameterTypes.put(param, type);
    }
  }

  /**
   * Performs invocation type inference on {@code invocation}. See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.5.2">JLS
   * 18.5.2</a>.
   *
   * @param invocation member reference tree
   * @return the result of inference
   * @throws FalseBoundException if inference fails because of the Java types
   */
  public InferenceResult infer(MemberReferenceTree invocation) throws FalseBoundException {

    ProperType target = context.inferenceTypeFactory.getTargetType();
    assert target != null : "@AssumeAssertion(nullness): a method reference has a target type";
    AbstractType target1 =
        InferenceType.create(
            target.getAnnotatedType(),
            context.maps.get(context.getPathToExpression().getParentPath().getLeaf()),
            context);
    target = (ProperType) target1.applyInstantiations();
    if (target == null) {
      throw new BugInCF("Target of method reference should not be null: %s", invocation);
    }

    List<AbstractType> functionTypeParams = target.getFunctionTypeParameterTypes();
    if (functionTypeParams == null) {
      throw new BugInCF(
          "Target of method reference is not a functional interface: %s: %s", invocation, target);
    }
    // The first parameter of the function type, `p1`, acts as the target reference of the
    // invocation for an unbound method reference.
    AbstractType p1 = functionTypeParams.isEmpty() ? null : functionTypeParams.get(0);
    CompileTimeDeclarationType compileTimeDecl =
        context.inferenceTypeFactory.compileTimeDeclarationType(invocation);
    Theta map =
        context.inferenceTypeFactory.createThetaForMethodReference(
            invocation, compileTimeDecl, p1, context);
    BoundSet b2 = createB2MethodRef(compileTimeDecl, functionTypeParams, map);
    AbstractType r = target.getFunctionTypeReturnType();
    BoundSet b3;
    if (r == null) {
      b3 = b2;
    } else {
      b3 = createB3(b2, invocation, compileTimeDecl, r, map);
    }

    List<Variable> thetaPrime = b3.resolve();
    // See the comment in infer(ExpressionTree, AnnotatedExecutableType) about unchecked conversion
    // that is necessary to resolve the bound set.
    b3.recordUncheckedConversionFor(invocation);

    return new InferenceResult(
        thetaPrime,
        new LinkedHashSet<>(context.needUncheckedConversion),
        b3.annoInferenceFailed,
        b3.errorMsg);
  }

  /**
   * Creates the bound set used to determine whether a method is applicable. This method is called
   * B2 in <a href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.5.1">JLS
   * Section 18.5.1</a>.
   *
   * <p>It does this by:
   *
   * <ol>
   *   <li value="1">Creating the inference variables and initializing their bounds based on the
   *                 type parameter declaration.
   *   <li value="2">Adding any bounds implied by the throws clause of {@code executableType}.
   *   <li value="3">Constructing constraints between formal parameters and arguments that are
   *                 "pertinent to applicability" (see <a
   *                 href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-15.html#jls-15.12.2.2">JLS
   *                 Section 15.12.2.2</a>). Generally, all arguments are pertinent to applicability
   *                 except: inexact method references, implicitly typed lambdas, or explicitly
   *                 typed lambdas whose return expression(s) are not pertinent.
   *   <li value="4">Reducing and incorporating those constraints, which finally produces B2.
   * </ol>
   *
   * <p>If unchecked conversion is necessary to reduce and incorporate those constraints, then this
   * method records that {@code invocation} needs unchecked conversion.
   *
   * @param invocation the method invocation or class instance creation whose arguments are {@code
   *     args}
   * @param executableType the type of the method or constructor invoked
   * @param args argument expression trees
   * @param map map of type variables to (inference) variables
   * @return bound set used to determine whether a method is applicable
   */
  public BoundSet createB2(
      ExpressionTree invocation,
      AbstractExecutableType executableType,
      List<? extends ExpressionTree> args,
      Theta map) {

    // boundSet starts as B0 and then is transformed into B2 and returned.
    BoundSet boundSet = BoundSet.initialBounds(map, context);

    // For all i (1 <= i <= p), if Pi appears in the throws clause of m, then the bound throws
    // alphai is implied. These bounds, if any, are incorporated with B0 to produce a new bound
    // set, B1.  The incorporation is done by side-effecting the variables in boundSet, so after
    // this
    // loop boundSet is B1.
    for (AbstractType thrownType : executableType.getThrownTypes(map)) {
      if (thrownType.isUseOfVariable()) {
        ((UseOfVariable) thrownType).setHasThrowsBound(true);
      }
    }

    ConstraintSet c = new ConstraintSet();
    List<AbstractType> formals = executableType.getParameterTypes(map, args.size());

    for (int i = 0; i < formals.size(); i++) {
      ExpressionTree ei = args.get(i);
      AbstractType fi = formals.get(i);

      if (!notPertinentToApplicability(ei, fi)) {
        c.add(new Expression("Argument constraint", ei, fi));
      }
    }
    // Constraints that these constraints give rise to may be reduced after B2 is created, while
    // B3 or B4 is incorporated.  Unchecked conversion that is necessary to reduce one of them is
    // still necessary for `invocation` to be applicable.
    c.setInvocation(invocation);

    BoundSet newBounds = c.reduce(context);
    if (newBounds.containsFalse()) {
      throw new BugInCF("Applicability constraints reduced to false for %s.", executableType);
    }
    // Incorporating the constraints into boundSet (which is B1) makes boundSet be B2.
    boundSet.incorporateToFixedPoint(newBounds);
    boundSet.recordUncheckedConversionFor(invocation);

    return boundSet;
  }

  /**
   * Same as {@link #createB2(ExpressionTree, AbstractExecutableType, List, Theta)}, but for method
   * references. A list of types is used instead of a list of arguments. These types are the types
   * of the formal parameters of the function type of the target type of the method reference.
   *
   * <p>If unchecked conversion is necessary for the compile-time declaration to be applicable, then
   * this method records that the method reference needs unchecked conversion.
   *
   * @param executableType the type of the method or constructor invoked
   * @param args types to use as arguments; this method does not modify it
   * @param map map of type variables to (inference) variables
   * @return bound set used to determine whether a method is applicable
   */
  public BoundSet createB2MethodRef(
      CompileTimeDeclarationType executableType, List<AbstractType> args, Theta map) {
    BoundSet b0 = BoundSet.initialBounds(map, context);

    // For all i (1 <= i <= p), if Pi appears in the throws clause of m, then the bound throws
    // alphai is implied. These bounds, if any, are incorporated with B0 to produce a new bound
    // set, B1.  The incorporation is done by side-effecting the variables in b0, so after this
    // loop b0 is B1.
    for (AbstractType thrownType : executableType.getThrownTypes(map)) {
      if (thrownType.isUseOfVariable()) {
        ((UseOfVariable) thrownType).setHasThrowsBound(true);
      }
    }

    ConstraintSet c = new ConstraintSet();
    List<AbstractType> formals = executableType.getParameterTypes(map, args.size());
    // https://docs.oracle.com/javase/specs/jls/se25/html/jls-15.html#jls-15.13.1 says:
    //   If ReferenceType is a raw type, and there exists a parameterization of this type,
    //   G<...>, that is a supertype of P1, the type to search is the result of capture
    //   conversion (§5.1.10) applied to G<...>; otherwise, the type to search is the same
    //   as the type of the first search.
    // Whichever of those two types is the type to search, no constraint is generated against P1.
    // JLS 18.2.1 generates no parameter constraints at all for an inexact method reference, and a
    // method reference whose ReferenceType is raw is always inexact (JLS 15.13.1).  JLS 15.13.1's
    // second search likewise drops P1: it requires only that P1 be a subtype of the raw
    // ReferenceType, which holds by construction here.  When G<...> exists,
    // createThetaForMethodReference has additionally instantiated the receiver's type arguments to
    // those of capture(G<...>), so formals.get(0) is determined by P1; a constraint against it
    // would add nothing to the bound set, and would in fact reduce to false, because capture
    // conversion produces fresh capture variables that P1's own type arguments are not subtypes
    // of.
    MemberReferenceTree methodRef = executableType.getMethodRef();
    boolean isRawTypedMemberReference =
        !args.isEmpty() && TreeUtils.isRawTypedMemberReference(methodRef);
    int firstArg = isRawTypedMemberReference ? 1 : 0;

    if (isRawTypedMemberReference
        && context.inferenceTypeFactory.getCapturedSupertype(methodRef, args.get(0)) == null) {
      // No parameterization G<...> of the raw ReferenceType is a supertype of P1, so JLS
      // 15.13.1's second search falls back to the raw ReferenceType itself: the compile-time
      // declaration's type is used as-is, unparameterized. Using a raw type in place of its
      // parameterization requires unchecked conversion (JLS 5.1.9), matching javac's
      // rawtypes/unchecked warning for this reference.
      b0.setPendingUncheckedConversion(true);
    }

    for (int i = firstArg; i < formals.size(); i++) {
      AbstractType ei = args.get(i);
      AbstractType fi = formals.get(i);
      String source =
          String.format(
              "Method reference: %s, constraint against arguments, index %s.",
              executableType.getMethodRef(), i);
      c.add(new Typing(source, ei, fi, Kind.TYPE_COMPATIBILITY));
    }
    // See the comment in createB2.
    c.setInvocation(methodRef);

    BoundSet newBounds = c.reduce(context);
    if (newBounds.containsFalse()) {
      throw new BugInCF(
          "Applicability constraints reduced to false for method reference %s.",
          executableType.getMethodRef());
    }
    // Incorporating the constraints into b0 (which is B1) makes b0 be B2.
    b0.incorporateToFixedPoint(newBounds);
    b0.recordUncheckedConversionFor(methodRef);

    return b0;
  }

  /**
   * Creates constraints against the target type of {@code invocation} and then reduces and
   * incorporates those constraints with {@code b2}. (See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.5.2.1">JLS
   * 18.5.2.1</a>.)
   *
   * @param b2 BoundSet created by {@link #createB2(ExpressionTree, AbstractExecutableType, List,
   *     Theta)} or {@link #createB2MethodRef}, which records whether {@code invocation} needs
   *     unchecked conversion
   * @param invocation a method or constructor invocation
   * @param executableType the type of the method or constructor invoked by {@code invocation}
   * @param target target type of the invocation
   * @param map map of type variables to (inference) variables
   * @return bound set created by constraints against the target type of the invocation
   */
  public BoundSet createB3(
      BoundSet b2,
      ExpressionTree invocation,
      AbstractExecutableType executableType,
      AbstractType target,
      Theta map) {
    AbstractType r = executableType.getReturnType(map);
    // At this point, `invocation` is in needUncheckedConversion only if reducing and incorporating
    // B2 needed unchecked conversion, as JLS 18.5.2.1 specifies.  Reducing the constraints of C,
    // which happens later, may also add `invocation` to needUncheckedConversion and so erase the
    // return type of its invocation type, but that does not affect B3.  This matches javac:
    // Infer#instantiateMethod decides whether to generate return constraints before it completes
    // the deferred attribution of arguments that are not pertinent to applicability, and
    // Attr#checkMethodIdInternal erases the return type afterward.
    if (context.needUncheckedConversion.contains(invocation)) {
      // If unchecked conversion was necessary for the method to be applicable during
      // constraint set reduction in 18.5.1, the constraint formula <|R| -> T> is reduced and
      // incorporated with B2.
      String source =
          "Constraint between method call type and target type for method call (unchecked"
              + " conversion): "
              + invocation;
      BoundSet b =
          new ConstraintSet(new Typing(source, r.getErased(), target, Kind.TYPE_COMPATIBILITY))
              .reduce(context);
      b2.incorporateToFixedPoint(b);
      return b2;

    } else if (r.isWildcardParameterizedType()) {
      // Otherwise, if r is a parameterized type, G<A1, ..., An>, and one of A1, ...,
      // An is a wildcard, then, for fresh inference variables B1, ..., Bn, the constraint
      // formula <G<B1, ..., Bn> -> T> is reduced and incorporated, along with the bound
      // G<B1, ..., Bn> = capture(G<A1, ..., An>), with B2.
      BoundSet b =
          CaptureBound.createAndIncorporateCaptureConstraint(r, target, invocation, context);
      b2.incorporateToFixedPoint(b);
      return b2;
    } else if (r.isUseOfVariable()) {
      Variable alpha = ((UseOfVariable) r).getVariable();
      // Should a type compatibility constraint be added?  The JLS gives three independent
      // alternatives, any one of which suffices.
      boolean compatibility;
      if (target.getTypeKind().isPrimitive()) {
        // The target type is a primitive type, and one of the primitive wrapper classes
        // mentioned in 5.1.7 is an instantiation, upper bound, or lower bound for alpha in B2.
        compatibility = alpha.getBounds().hasPrimitiveWrapperBound();
      } else {
        // The target type is a reference type, but is not a wildcard-parameterized type, and
        // either
        // i) B2 contains a bound of one of the forms alpha = S or S <: alpha, where S is a
        // wildcard-parameterized type, or
        // ii) B2 contains two bounds of the forms S1 <: alpha and S2 <: alpha, where S1 and S2
        // have supertypes that are two different parameterizations of the same generic class or
        // interface.
        compatibility =
            !target.isWildcardParameterizedType()
                && (alpha.getBounds().hasWildcardParameterizedLowerOrEqualBound()
                    || alpha.getBounds().hasLowerBoundDifferentParam());
        // The target type is a parameterization of a generic class or interface, G, and B2
        // contains a bound of one of the forms alpha = S or S <: alpha, where there exists no
        // type of the form G<...> that is a supertype of S, but the raw type |G<...>| is a
        // supertype of S.
        compatibility |=
            target.isParameterizedType() && alpha.getBounds().hasRawTypeLowerOrEqualBound(target);
      }
      if (compatibility) {
        BoundSet resolve = Resolution.resolve(alpha, b2, context);
        ProperType alphaInstantiation = alpha.getInstantiation();
        assert alphaInstantiation != null : "@AssumeAssertion(nullness): alpha was just resolved";
        ProperType u = (ProperType) alphaInstantiation.capture(context);
        String source =
            "Constraint between method call type and target type for method call (compatibility"
                + " constraint): "
                + invocation;

        ConstraintSet constraintSet =
            new ConstraintSet(new Typing(source, u, target, Kind.TYPE_COMPATIBILITY));
        BoundSet newBounds = constraintSet.reduce(context);
        resolve.incorporateToFixedPoint(newBounds);
        return resolve;
      }
      if (target.getTypeKind().isPrimitive()) {
        // None of the three cases above applies, so the JLS reduces the constraint formula
        // <R theta -> T>.  Because T is primitive, that reduces to the equality constraint
        // <R theta = B>, where B is the result of boxing conversion applied to T.  Equality
        // requires the qualifiers on R theta to be the same as the qualifiers on B, which is
        // too strong; a qualifier on a boxed primitive type is often not a legal instantiation
        // of the method's type variable.  So, reduce a subtyping constraint instead.
        String source =
            "Constraint between method call type and target type for method call: " + invocation;

        ConstraintSet constraintSet =
            new ConstraintSet(new Typing(source, r, target, Kind.SUBTYPE));
        BoundSet newBounds = constraintSet.reduce(context);
        b2.incorporateToFixedPoint(newBounds);
        return b2;
      }
    }
    String source =
        "Constraint between method call type and target type for method call:" + invocation;
    ConstraintSet constraintSet =
        new ConstraintSet(new Typing(source, r, target, Kind.TYPE_COMPATIBILITY));
    BoundSet newBounds = constraintSet.reduce(context);
    b2.incorporateToFixedPoint(newBounds);
    return b2;
  }

  /**
   * Creates the constraints between the formal parameters and arguments that are not pertinent to
   * applicability. (See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.5.2.2">JLS
   * 18.5.2.2</a>.)
   *
   * @param invocation the method invocation or class instance creation whose arguments are {@code
   *     args}
   * @param executableType type of method invoked
   * @param args argument expression trees
   * @param map map from type variable to inference variable
   * @return the constraints between the formal parameters and arguments that are not pertinent to
   *     applicability
   */
  public ConstraintSet createC(
      ExpressionTree invocation,
      AbstractExecutableType executableType,
      List<? extends ExpressionTree> args,
      Theta map) {
    ConstraintSet c = new ConstraintSet();
    List<AbstractType> formals = executableType.getParameterTypes(map, args.size());

    for (int i = 0; i < formals.size(); i++) {
      ExpressionTree ei = args.get(i);
      AbstractType fi = formals.get(i);
      if (notPertinentToApplicability(ei, fi)) {
        c.add(new Expression("Argument constraint", ei, fi));
      }
      c.addAll(createAdditionalArgConstraints(ei, fi, map));
    }
    // If unchecked conversion is necessary to reduce one of these constraints, then `invocation`
    // needs unchecked conversion.  The constraints of nested invocations already have their own
    // invocation.
    c.setInvocation(invocation);

    return c;
  }

  /**
   * Adds argument constraints for the argument {@code ei} and its subexpressions. These are in
   * addition to the constraints added in {@link #createC(ExpressionTree, AbstractExecutableType,
   * List, Theta)}.
   *
   * <p>It does this by traversing {@code ei} if it is a method reference, lambda, method
   * invocation, new class tree, conditional expression, switch expression, or parenthesized
   * expression.
   *
   * <p>If {@code ei} is a method invocation or new class tree, that expression might require type
   * argument inference. In that case, the additional variables, bounds, and constraints are added
   * here.
   *
   * <p>(See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.5.2.2">JLS
   * 18.5.2.2</a>.)
   *
   * @param ei expression that is an argument to a method that corresponds to the formal parameter
   *     whose type is {@code fi}
   * @param fi type that is the formal parameter to a method whose corresponding argument is {@code
   *     ei}
   * @param map map from type variable to inference variable
   * @return the additional argument constraints
   */
  private ConstraintSet createAdditionalArgConstraints(
      ExpressionTree ei, AbstractType fi, Theta map) {
    ConstraintSet c = new ConstraintSet();

    switch (ei.getKind()) {
      case MEMBER_REFERENCE -> c.add(new CheckedExceptionConstraint(ei, fi, map));
      case LAMBDA_EXPRESSION -> {
        c.add(new CheckedExceptionConstraint(ei, fi, map));
        LambdaExpressionTree lambda = (LambdaExpressionTree) ei;
        if (TreeUtils.isImplicitlyTypedLambda(lambda)) {
          // Record where this lambda's parameters get their types from, so that a request for one
          // of them can be answered from this inference instead of re-deriving the lambda's target
          // type, which would re-enter inference for the invocation that the lambda is an
          // argument of.
          context.addLambdaParamTargets(lambda.getParameters(), fi);
        }
        if (LambdaBodyConstraint.mustDefer(lambda, fi)) {
          // The lambda is implicitly typed and its parameters do not have types yet, so the body
          // cannot be examined.  Defer the body's constraints; JLS 18.5.2.2 resolves this
          // constraint's input variables -- the variables that the parameter types contain --
          // before reducing it.  See LambdaBodyConstraint.
          c.add(new LambdaBodyConstraint(lambda, fi));
        } else {
          for (ExpressionTree expression : TreeUtils.getReturnedExpressions(lambda)) {
            c.addAll(createAdditionalArgConstraintsNoLambda(expression));
          }
        }
      }
      case METHOD_INVOCATION, NEW_CLASS -> {
        if (TreeUtils.isPolyExpression(ei)) {
          c.addAll(createAdditionalArgConstraintsForInvocation(ei));
        }
      }
      case PARENTHESIZED ->
          c.addAll(createAdditionalArgConstraints(TreeUtils.withoutParens(ei), fi, map));
      case CONDITIONAL_EXPRESSION -> {
        ConditionalExpressionTree conditional = (ConditionalExpressionTree) ei;
        c.addAll(createAdditionalArgConstraints(conditional.getTrueExpression(), fi, map));
        c.addAll(createAdditionalArgConstraints(conditional.getFalseExpression(), fi, map));
      }
      case SWITCH_EXPRESSION -> {
        SwitchExpressionScanner<Void, Void> scanner =
            new FunctionalSwitchExpressionScanner<>(
                (ExpressionTree tree, Void unused) -> {
                  c.addAll(createAdditionalArgConstraints(tree, fi, map));
                  return null;
                },
                (c1, c2) -> null);
        scanner.scanSwitchExpression((SwitchExpressionTree) ei, null);
      }
      default -> {} // no constraints
    }

    return c;
  }

  /**
   * Returns the additional argument constraints (see <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.5.2.2">JLS
   * 18.5.2.2</a>) produced by {@code invocation}, a poly method invocation or new class tree that
   * is itself an argument (or, transitively, part of an argument) of another invocation under
   * inference.
   *
   * @param invocation a poly method invocation tree or new class tree
   * @return the additional argument constraints produced by {@code invocation}
   */
  private ConstraintSet createAdditionalArgConstraintsForInvocation(ExpressionTree invocation) {
    List<? extends ExpressionTree> args;
    if (invocation instanceof NewClassTree newClassTree) {
      args = newClassTree.getArguments();
    } else {
      args = ((MethodInvocationTree) invocation).getArguments();
    }
    AbstractExecutableType executableType =
        context.inferenceTypeFactory.getTypeOfMethodAdaptedToUse(invocation);
    Theta newMap =
        context.inferenceTypeFactory.createThetaForInvocation(invocation, executableType, context);
    ConstraintSet set = context.inference.createC(invocation, executableType, args, newMap);
    set.applyInstantiations();
    return set;
  }

  /**
   * Recursively searches for method invocations and new class trees. If any are found, the
   * additional variables, bounds, and constraints are returned. This method is called by {@link
   * #createAdditionalArgConstraints(ExpressionTree, AbstractType, Theta)} when that method
   * encounters a lambda. This method is different because it does not add checked exception
   * constraints for lambdas or method references.
   *
   * @param expression expression to search
   * @return additional constraints
   */
  public ConstraintSet createAdditionalArgConstraintsNoLambda(ExpressionTree expression) {
    ConstraintSet c = new ConstraintSet();

    switch (expression.getKind()) {
      case LAMBDA_EXPRESSION -> {
        LambdaExpressionTree lambda = (LambdaExpressionTree) expression;
        for (ExpressionTree returnedExpression : TreeUtils.getReturnedExpressions(lambda)) {
          c.addAll(createAdditionalArgConstraintsNoLambda(returnedExpression));
        }
      }
      case METHOD_INVOCATION, NEW_CLASS -> {
        if (TreeUtils.isPolyExpression(expression)) {
          c.addAll(createAdditionalArgConstraintsForInvocation(expression));
        }
      }
      case PARENTHESIZED ->
          c.addAll(createAdditionalArgConstraintsNoLambda(TreeUtils.withoutParens(expression)));
      case CONDITIONAL_EXPRESSION -> {
        ConditionalExpressionTree conditional = (ConditionalExpressionTree) expression;
        c.addAll(createAdditionalArgConstraintsNoLambda(conditional.getTrueExpression()));
        c.addAll(createAdditionalArgConstraintsNoLambda(conditional.getFalseExpression()));
      }
      case SWITCH_EXPRESSION -> {
        SwitchExpressionScanner<Void, Void> scanner =
            new FunctionalSwitchExpressionScanner<>(
                (ExpressionTree tree, Void unused) -> {
                  c.addAll(createAdditionalArgConstraintsNoLambda(tree));
                  return null;
                },
                (c1, c2) -> null);
        scanner.scanSwitchExpression((SwitchExpressionTree) expression, null);
      }
      default -> {} // no constraints
    }

    return c;
  }

  /**
   * <a href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-15.html#jls-15.12.2.2">JLS
   * 15.12.2.2</a> (Assuming the method is a generic method and the method invocation does not
   * provide explicit type arguments)
   *
   * @param expressionTree expression tree
   * @param formalParameterType the formal parameter type of the method invocation
   * @return true if {@code expressionTree} is not pertinent to applicability
   */
  private boolean notPertinentToApplicability(
      ExpressionTree expressionTree, AbstractType formalParameterType) {
    switch (expressionTree.getKind()) {
      case LAMBDA_EXPRESSION -> {
        LambdaExpressionTree lambda = (LambdaExpressionTree) expressionTree;
        if (TreeUtils.isImplicitlyTypedLambda(lambda) || formalParameterType.isUseOfVariable()) {
          // An implicitly typed lambda expression.
          return true;
        } else {
          // An explicitly typed lambda expression whose body is a block,
          // where at least one result expression is not pertinent to applicability.
          // An explicitly typed lambda expression whose body is an expression that is
          // not pertinent to applicability.
          AbstractType funcReturn = formalParameterType.getFunctionTypeReturnType();
          if (funcReturn == null) {
            // Either formalParameterType is not a functional interface, or its function type
            // returns void. In the latter case the lambda has no result expressions, so it is
            // pertinent to applicability.
            return false;
          }
          for (ExpressionTree result : TreeUtils.getReturnedExpressions(lambda)) {
            if (notPertinentToApplicability(result, funcReturn)) {
              return true;
            }
          }
          return false;
        }
      }
      case MEMBER_REFERENCE -> {
        // An inexact method reference expression.
        return formalParameterType.isUseOfVariable()
            || !TreeUtils.isExactMethodReference((MemberReferenceTree) expressionTree);
      }
      case PARENTHESIZED -> {
        // A parenthesized expression whose contained expression is not pertinent to
        // applicability.
        return notPertinentToApplicability(
            TreeUtils.withoutParens(expressionTree), formalParameterType);
      }
      case CONDITIONAL_EXPRESSION -> {
        ConditionalExpressionTree conditional = (ConditionalExpressionTree) expressionTree;
        // A conditional expression whose second or third operand is not pertinent to
        // applicability.
        return notPertinentToApplicability(conditional.getTrueExpression(), formalParameterType)
            || notPertinentToApplicability(conditional.getFalseExpression(), formalParameterType);
      }
      case SWITCH_EXPRESSION -> {
        SwitchExpressionScanner<Boolean, Void> scanner =
            new FunctionalSwitchExpressionScanner<>(
                (ExpressionTree tree, Void unused) ->
                    notPertinentToApplicability(tree, formalParameterType),
                (r1, r2) -> (r1 != null && r1) || (r2 != null && r2));
        return scanner.scanSwitchExpression((SwitchExpressionTree) expressionTree, null);
      }
      default -> {
        return false;
      }
    }
  }

  /**
   * Returns the result of reducing and incorporating the set of constraints, {@code c}. The
   * constraints must be reduced in a particular order. See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.5.2.2">JLS
   * 18.5.2.2</a>.
   *
   * @param b3 bound set created by the previous inference step that is side-effected and returned
   * @param c constraints that are reduced and incorporated
   * @return the result of reducing and incorporating the set of constraints
   */
  private BoundSet getB4(BoundSet b3, ConstraintSet c) {
    while (!c.isEmpty()) {
      // C might contain new variables that have not yet been added to the b3 bound set.
      // Each iteration might create a new Theta and new variables.
      Set<Variable> newVariables = c.getAllInferenceVariables();

      ConstraintSet subset = ConstraintSet.getClosedSubset(c, b3.getDependencies(newVariables));
      Set<Variable> alphas = subset.getAllInputVariables();
      if (!alphas.isEmpty()) {
        // First resolve only the variables with proper bounds.
        for (Variable alpha : new ArrayList<>(alphas)) {
          if (alpha.getBounds().onlyProperBounds()) {
            Resolution.resolve(alpha, b3, context);
            alphas.remove(alpha);
          }
        }
        c.applyInstantiations();
      }
      if (!alphas.isEmpty()) {
        // Resolve any remaining variables that have bounds that are variable or inference
        // types.
        Resolution.resolve(alphas, b3, context);
        c.applyInstantiations();
      }
      c.remove(subset);
      BoundSet newBounds = subset.reduce(context);
      b3.incorporateToFixedPoint(newBounds);
    }
    return b3;
  }
}
