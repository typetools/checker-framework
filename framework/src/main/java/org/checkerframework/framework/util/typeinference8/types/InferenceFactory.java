package org.checkerframework.framework.util.typeinference8.types;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberReferenceTree.ReferenceMode;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.util.TreePath;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Types;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.interning.qual.Interned;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.TypeVariableSubstitutor;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.typeinference8.constraint.ConstraintSet;
import org.checkerframework.framework.util.typeinference8.constraint.TypeConstraint;
import org.checkerframework.framework.util.typeinference8.constraint.Typing;
import org.checkerframework.framework.util.typeinference8.util.CheckedExceptionsUtil;
import org.checkerframework.framework.util.typeinference8.util.CheckedExceptionsUtil.ThrownCheckedException;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext.ReplacedTypes;
import org.checkerframework.framework.util.typeinference8.util.Theta;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.SwitchExpressionScanner;
import org.checkerframework.javacutil.SwitchExpressionScanner.FunctionalSwitchExpressionScanner;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TreeUtils.MemberReferenceKind;
import org.checkerframework.javacutil.TypeAnnotationUtils;
import org.checkerframework.javacutil.TypesUtils;

/** Factory that creates AbstractTypes. */
public class InferenceFactory {

  /** AnnotatedTypeFactory used to get annotated types. */
  private final AnnotatedTypeFactory typeFactory;

  /** Stores information about the current inference problem being solved. */
  private final Java8InferenceContext context;

  /**
   * Creates an inference factory.
   *
   * @param context the context
   */
  public InferenceFactory(Java8InferenceContext context) {
    this.context = context;
    this.typeFactory = context.typeFactory;
  }

  /**
   * Returns the capture-converted parameterization {@code capture(G<...>)} of the qualifier type of
   * {@code memRef} that is a supertype of P1, as specified by the second search in JLS 15.13.1.
   * This is used to fix the class's type arguments for a method reference of the form {@code
   * ReferenceType :: Identifier} where {@code ReferenceType} is raw.
   *
   * <p>Returns null if no parameterization {@code G<...>} of the raw {@code ReferenceType} is a
   * supertype of P1, in which case the class's type arguments are inferred after all.
   *
   * @param memRef a method reference
   * @param p1 the first parameter type of the function type of the target type of {@code memRef},
   *     which acts as the target reference of the invocation
   * @return the capture-converted supertype of the qualifier type, or null if no parameterization
   *     {@code G<...>} exists
   */
  public @Nullable AnnotatedTypeMirror getCapturedSupertype(
      MemberReferenceTree memRef, @Nullable AbstractType p1) {
    if (p1 == null || !TreeUtils.isRawTypedMemberReference(memRef)) {
      return null;
    }
    AbstractType p1AsSuper = p1.asSuper(TreeUtils.typeOf(memRef.getQualifierExpression()));
    if (p1AsSuper == null || p1AsSuper.isRaw()) {
      // P1 is not a subtype of ReferenceType, or its only such supertype is raw, so there is no
      // parameterization `G<...>` to use.
      return null;
    }

    assert p1.isProper();
    // JLS 15.13.1 capture-converts `G<...>`, so the signature of the compile-time declaration is
    // expressed in capture variables rather than in the wildcards of `G<...>`.
    return p1AsSuper.capture(context).getAnnotatedType();
  }

  /**
   * Creates a {@link Variable} for {@code typeMirror}'s type parameters and for the type parameters
   * of every type lexically enclosing {@code typeMirror} (e.g., for {@code Outer<A>.Inner<B>}, both
   * {@code A} and {@code B}), adding each to {@code map} and to {@code classTypeArgVars}. Enclosing
   * types are added before {@code typeMirror}'s own type parameters, so that the order of {@code
   * classTypeArgVars} matches the order produced by {@link #addCapturedTypeArguments}.
   *
   * @param typeMirror a possibly-nested declared type, e.g., the qualifier type of a raw or
   *     diamond-instantiated method reference
   * @param type the annotated version of {@code typeMirror}
   * @param memRef the method reference for which {@code typeMirror} is the qualifier type
   * @param context the context
   * @param map the mapping from type variable to inference variable to add to
   * @param classTypeArgVars the list of variables to add to
   */
  private static void createVariables(
      DeclaredType typeMirror,
      AnnotatedDeclaredType type,
      MemberReferenceTree memRef,
      Java8InferenceContext context,
      Theta map,
      List<Variable> classTypeArgVars) {
    TypeMirror enclosingTypeMirror = typeMirror.getEnclosingType();
    if (enclosingTypeMirror.getKind() == TypeKind.DECLARED) {
      AnnotatedDeclaredType enclosingType = type.getEnclosingType();
      assert enclosingType != null
          : "@AssumeAssertion(nullness): the underlying type has a declared enclosing type";
      createVariables(
          (DeclaredType) enclosingTypeMirror,
          enclosingType,
          memRef,
          context,
          map,
          classTypeArgVars);
    }
    Iterator<AnnotatedTypeMirror> iter = type.getTypeArguments().iterator();
    for (TypeMirror typeArgMirror : typeMirror.getTypeArguments()) {
      if (typeArgMirror.getKind() != TypeKind.TYPEVAR) {
        throw new BugInCF("Expected type variable, found: %s", typeArgMirror);
      }
      TypeVariable pl = (TypeVariable) typeArgMirror;
      AnnotatedTypeVariable atv = (AnnotatedTypeVariable) iter.next();
      @SuppressWarnings("interning:interned.object.creation") // no equal variable is created
      Variable al = new @Interned Variable(atv, pl, memRef, context, map);
      map.put(pl, al);
      classTypeArgVars.add(al);
    }
  }

  /**
   * Adds the type arguments of {@code type} and of every type lexically enclosing {@code type} to
   * {@code result}, enclosing types first. Mirrors {@link #createVariables} so that the resulting
   * list lines up with {@code classTypeArgVars}.
   *
   * @param type a possibly-nested annotated declared type
   * @param result the list of type arguments to add to
   */
  private static void addCapturedTypeArguments(
      AnnotatedDeclaredType type, List<AnnotatedTypeMirror> result) {
    AnnotatedDeclaredType enclosingType = type.getEnclosingType();
    if (enclosingType != null) {
      addCapturedTypeArguments(enclosingType, result);
    }
    result.addAll(type.getTypeArguments());
  }

  /**
   * Returns the target type for the expression for which type arguments are being inferred.
   *
   * @return target type for the expression for which type arguments are being inferred
   */
  public @Nullable ProperType getTargetType() {
    GenericAnnotatedTypeFactory<?, ?, ?, ?> factory =
        (GenericAnnotatedTypeFactory<?, ?, ?, ?>) context.typeFactory;
    TreePath path = context.getPathToExpression();
    Tree contextTree = TreePathUtil.getContextForPolyExpression(path);
    if (contextTree == null) {
      AnnotatedTypeMirror dummy = factory.getDummyAssignedTo((ExpressionTree) path.getLeaf());
      if (dummy == null || dummy.containsCapturedTypes()) {
        return null;
      }
      return new ProperType(dummy, this.context);
    }

    switch (contextTree.getKind()) {
      case ASSIGNMENT -> {
        ExpressionTree variable = ((AssignmentTree) contextTree).getVariable();
        AnnotatedTypeMirror atm = factory.getAnnotatedTypeLhs(variable);
        return new ProperType(atm, this.context);
      }
      case TYPE_CAST -> {
        Tree cast = ((TypeCastTree) contextTree).getType();
        AnnotatedTypeMirror castType = factory.getAnnotatedTypeFromTypeTree(cast);
        return new ProperType(castType, this.context);
      }
      case VARIABLE -> {
        AnnotatedTypeMirror variableAtm = assignedToVariable(factory, contextTree);
        return new ProperType(variableAtm, this.context);
      }
      case METHOD_INVOCATION -> {
        MethodInvocationTree methodInvocation = (MethodInvocationTree) contextTree;

        AnnotatedExecutableType executableType =
            factory.methodFromUseWithoutTypeArgInference(methodInvocation).executableType();

        AnnotatedTypeMirror paramType =
            assignedToExecutable(
                path,
                methodInvocation,
                methodInvocation.getArguments(),
                executableType.getParameterTypes());
        return new ProperType(paramType, this.context);
      }
      case NEW_CLASS -> {
        NewClassTree newClassTree = (NewClassTree) contextTree;
        AnnotatedExecutableType constructorType =
            factory.constructorFromUseWithoutTypeArgInference(newClassTree).executableType();
        AnnotatedTypeMirror constATM =
            assignedToExecutable(
                path,
                newClassTree,
                newClassTree.getArguments(),
                TreeUtils.parametersForArguments(
                    constructorType.getElement(),
                    newClassTree,
                    constructorType.getParameterTypes()));
        return new ProperType(constATM, this.context);
      }
      case NEW_ARRAY -> {
        NewArrayTree newArrayTree = (NewArrayTree) contextTree;
        AnnotatedArrayType type = factory.getAnnotatedType(newArrayTree);
        AnnotatedTypeMirror component = type.getComponentType();
        return new ProperType(component, this.context);
      }
      case LAMBDA_EXPRESSION -> {
        LambdaExpressionTree lambdaTree = (LambdaExpressionTree) contextTree;
        AnnotatedExecutableType fninf = factory.getFunctionTypeFromTree(lambdaTree);
        AnnotatedTypeMirror res = fninf.getReturnType();
        if (res.getKind() == TypeKind.VOID) {
          return null;
        }
        return new ProperType(res, this.context);
      }
      case RETURN -> {
        Tree enclosing = TreePathUtil.enclosingMethodOrLambda(path);
        assert enclosing != null
            : "@AssumeAssertion(nullness): a return statement is in a method or lambda";
        if (enclosing instanceof MethodTree methodTree) {
          AnnotatedTypeMirror res = factory.getMethodReturnType(methodTree);
          return new ProperType(res, this.context);
        } else {
          LambdaExpressionTree lambdaTree = (LambdaExpressionTree) enclosing;
          AnnotatedExecutableType fninf = factory.getFunctionTypeFromTree(lambdaTree);
          AnnotatedTypeMirror res = fninf.getReturnType();
          return new ProperType(res, this.context);
        }
      }
      default -> {
        if (contextTree.getKind().asInterface() == CompoundAssignmentTree.class) {
          // 11 Tree kinds are compound assignments, so don't use it in the switch
          ExpressionTree var = ((CompoundAssignmentTree) contextTree).getVariable();
          AnnotatedTypeMirror res = factory.getAnnotatedTypeLhs(var);

          return new ProperType(res, this.context);
        } else {
          throw new BugInCF(
              "Unexpected assignment context.%nKind: %s%nTree: %s",
              contextTree.getKind(), contextTree);
        }
      }
    }
  }

  /**
   * If the variable's type is a type variable, returns getAnnotatedTypeLhsNoTypeVarDefault(tree).
   * Rationale:
   *
   * <p>For example:
   *
   * <pre>{@code
   * <S> S bar () {...}
   *
   * <T> T foo(T p) {
   *     T local = bar();
   *     return local;
   *   }
   * }</pre>
   *
   * During type argument inference of {@code bar}, the assignment context is {@code local}. If the
   * local variable default is used, then the assignment context type is {@code @Nullable T} and the
   * type argument inferred for {@code bar()} is {@code @Nullable T}. And an incompatible types in
   * return error is issued.
   *
   * <p>If, instead, the local variable default is not applied, then the assignment context type is
   * {@code T} (with lower bound {@code @NonNull Void} and upper bound {@code @Nullable Object}) and
   * the type argument inferred for {@code bar()} is {@code T}. During dataflow, the type of {@code
   * local} is refined to {@code T} and the return is legal.
   *
   * <p>If the assignment context type was a declared type, for example:
   *
   * <pre>{@code
   * <S> S bar () {...}
   * Object foo() {
   *     Object local = bar();
   *     return local;
   * }
   * }</pre>
   *
   * The local variable default must be used or else the assignment context type is missing an
   * annotation. So, an incompatible types in return error is issued in the above code. We could
   * improve type argument inference in this case by using the lower bound of {@code S} instead of
   * the local variable default.
   *
   * @param atypeFactory AnnotatedTypeFactory
   * @param assignmentContext VariableTree
   * @return AnnotatedTypeMirror of assignment context
   */
  public static AnnotatedTypeMirror assignedToVariable(
      AnnotatedTypeFactory atypeFactory, Tree assignmentContext) {
    if (atypeFactory instanceof GenericAnnotatedTypeFactory<?, ?, ?, ?> gatf) {
      return gatf.getAnnotatedTypeLhsNoTypeVarDefault(assignmentContext);
    } else {
      return atypeFactory.getAnnotatedType(assignmentContext);
    }
  }

  /**
   * Returns the rhs of the assignment of an argument and its formal parameter.
   *
   * @param path path to the argument
   * @param invocation a method or constructor invocation
   * @param arguments the argument expression trees
   * @param paramTypes the types of the formal parameters of the method or constructor that
   *     correspond to {@code arguments}; see {@link TreeUtils#parametersForArguments}
   * @return the rhs of the assignment of an argument and its formal parameter
   */
  private static AnnotatedTypeMirror assignedToExecutable(
      TreePath path,
      ExpressionTree invocation,
      List<? extends ExpressionTree> arguments,
      List<AnnotatedTypeMirror> paramTypes) {
    int treeIndex = argumentIndex(path, invocation, arguments);

    if (treeIndex >= paramTypes.size() - 1 && TreeUtils.isVarargsCall(invocation)) {
      treeIndex = paramTypes.size() - 1;
      AnnotatedTypeMirror typeMirror = paramTypes.get(treeIndex);
      return ((AnnotatedArrayType) typeMirror).getComponentType();
    }

    return paramTypes.get(treeIndex);
  }

  /**
   * Returns the index in {@code arguments} of the argument that contains the tree at the leaf of
   * {@code path}. Throws {@link BugInCF} if no argument contains that tree.
   *
   * @param path path to an expression whose target type is being computed
   * @param invocation a method or constructor invocation; used only in the error message
   * @param arguments the argument expression trees of {@code invocation}
   * @return the index in {@code arguments} of the argument that contains the tree at the leaf of
   *     {@code path}
   */
  private static int argumentIndex(
      TreePath path, ExpressionTree invocation, List<? extends ExpressionTree> arguments) {
    for (int i = 0; i < arguments.size(); ++i) {
      if (isArgument(path, arguments.get(i))) {
        return i;
      }
    }
    throw new BugInCF(
        "Not an argument of the invocation. tree: %s invocation: %s", path.getLeaf(), invocation);
  }

  /**
   * Returns true if argumentTree is the tree at the leaf of path. If tree is a conditional
   * expression, isArgument is called recursively on the true and false expressions. If tree is a
   * switch expression, isArgument is called recursively on all yielded expressions.
   *
   * @param path a tree path that might contain {@code argumentTree}
   * @param argumentTree an expression tree that might be in {@code path}
   * @return true if argumentTree is the tree at the leaf of path
   */
  @SuppressWarnings("interning:not.interned") // Checking for exact object.
  private static boolean isArgument(TreePath path, ExpressionTree argumentTree) {
    argumentTree = TreeUtils.withoutParens(argumentTree);
    if (argumentTree == path.getLeaf()) {
      return true;
    } else if (argumentTree instanceof ConditionalExpressionTree conditionalExpressionTree) {
      return isArgument(path, conditionalExpressionTree.getTrueExpression())
          || isArgument(path, conditionalExpressionTree.getFalseExpression());
    } else if (argumentTree instanceof SwitchExpressionTree switchExpressionTree) {
      SwitchExpressionScanner<Boolean, Void> scanner =
          new FunctionalSwitchExpressionScanner<>(
              (tree, unused) -> isArgument(path, tree),
              (r1, r2) -> (r1 != null && r1) || (r2 != null && r2));
      return scanner.scanSwitchExpression(switchExpressionTree, null);
    }
    return false;
  }

  /**
   * Returns the type of the receiver of {@code tree}, or null if {@code tree} does not have a
   * receiver.
   *
   * @param tree an expression tree
   * @return the type of the receiver of {@code tree}, or null if {@code tree} does not have a
   *     receiver
   */
  private static @Nullable DeclaredType getReceiverType(ExpressionTree tree) {
    Tree receiverTree;
    if (tree instanceof NewClassTree nct) {
      receiverTree = nct.getEnclosingExpression();
      if (receiverTree == null && nct.getClassBody() == null) {
        TypeMirror t = TreeUtils.elementFromUse(nct).getReceiverType();
        if (t instanceof DeclaredType dt) {
          return dt;
        }
        return null;
      }
    } else {
      receiverTree = TreeUtils.getReceiverTree(tree);
    }

    if (receiverTree == null) {
      return null;
    }
    TypeMirror type = TreeUtils.typeOf(receiverTree);
    if (type.getKind() == TypeKind.TYPEVAR) {
      return (DeclaredType) ((TypeVariable) type).getUpperBound();
    }
    return type.getKind() == TypeKind.DECLARED ? (DeclaredType) type : null;
  }

  /**
   * Returns ExecutableType of the method invocation or new class tree adapted to the call site.
   *
   * @param expressionTree a method invocation or new class tree
   * @param context the context
   * @return ExecutableType of the method invocation or new class tree adapted to the call site
   */
  public static ExecutableType getTypeOfMethodAdaptedToUse(
      ExpressionTree expressionTree, Java8InferenceContext context) {
    assert expressionTree instanceof NewClassTree || expressionTree instanceof MethodInvocationTree;

    ExecutableElement ele = (ExecutableElement) TreeUtils.elementFromUse(expressionTree);
    ExecutableType executableType = null;
    // First adapt to receiver
    if (!ElementUtils.isStatic(ele)) {
      DeclaredType receiverType = getReceiverType(expressionTree);
      if (receiverType == null && expressionTree instanceof MethodInvocationTree) {
        receiverType = context.enclosingType;
      } else if (receiverType != null) {
        receiverType = (DeclaredType) context.types.capture((Type) receiverType);
      }

      while (receiverType != null
          && context.types.asSuper((Type) receiverType, (Symbol) ele.getEnclosingElement())
              == null) {
        TypeMirror enclosing = receiverType.getEnclosingType();
        if (enclosing == null || enclosing.getKind() != TypeKind.DECLARED) {
          if (expressionTree instanceof NewClassTree) {
            // No receiver for the constructor.
            executableType = (ExecutableType) ele.asType();
            break;
          } else {
            throw new BugInCF("Method not found");
          }
        }
        receiverType = (DeclaredType) enclosing;
      }
      if (receiverType == null) {
        executableType = (ExecutableType) ele.asType();
      } else if (executableType == null) {
        javax.lang.model.util.Types types = context.env.getTypeUtils();
        executableType = (ExecutableType) types.asMemberOf(receiverType, ele);
      }
    } else {
      executableType = (ExecutableType) TreeUtils.elementFromUse(expressionTree).asType();
    }

    // Adapt to class type arguments.
    if (expressionTree instanceof NewClassTree newClassTree
        && !TreeUtils.isDiamondTree(expressionTree)) {
      List<? extends Tree> typeArgs = TreeUtils.getTypeArgumentsToNewClassTree(newClassTree);
      if (!typeArgs.isEmpty()) {
        ExecutableElement e = TreeUtils.elementFromUse(newClassTree);
        TypeElement classElt = ElementUtils.enclosingTypeElement(e);
        assert classElt != null : "@AssumeAssertion(nullness): a constructor is in a class";
        List<? extends TypeParameterElement> typeParams = classElt.getTypeParameters();
        List<TypeVariable> typeVariables = new ArrayList<>();
        for (TypeParameterElement typeParam : typeParams) {
          typeVariables.add((TypeVariable) typeParam.asType());
        }
        List<TypeMirror> args = new ArrayList<>();
        for (Tree arg : typeArgs) {
          args.add(TreeUtils.typeOf(arg));
        }
        executableType =
            (ExecutableType)
                TypesUtils.substitute(executableType, typeVariables, args, context.env);
      } else if (TypesUtils.isRaw(TreeUtils.typeOf(newClassTree))) {
        executableType = (ExecutableType) context.types.erasure((Type) executableType);
      }
    }
    // Adapt to explicit method type arguments.
    List<? extends Tree> typeArgs;
    if (expressionTree instanceof MethodInvocationTree mit) {
      typeArgs = mit.getTypeArguments();
    } else {
      typeArgs = ((NewClassTree) expressionTree).getTypeArguments();
    }
    if (typeArgs.isEmpty()) {
      return executableType;
    }
    List<? extends TypeParameterElement> typeParams = ele.getTypeParameters();
    List<TypeVariable> typeVariables = new ArrayList<>();
    for (TypeParameterElement typeParam : typeParams) {
      typeVariables.add((TypeVariable) typeParam.asType());
    }

    List<TypeMirror> args = new ArrayList<>();
    for (Tree arg : typeArgs) {
      args.add(TreeUtils.typeOf(arg));
    }

    return (ExecutableType) TypesUtils.substitute(executableType, typeVariables, args, context.env);
  }

  /**
   * Returns the least upper bound of {@code tm1} and {@code tm2}.
   *
   * @param processingEnv the processing environment
   * @param tm1 a type
   * @param tm2 a type
   * @return the least upper bound of {@code tm1} and {@code tm2}
   */
  public static TypeMirror lub(
      ProcessingEnvironment processingEnv, TypeMirror tm1, TypeMirror tm2) {
    Type t1 = TypeAnnotationUtils.unannotatedType(tm1);
    Type t2 = TypeAnnotationUtils.unannotatedType(tm2);
    JavacProcessingEnvironment javacEnv = (JavacProcessingEnvironment) processingEnv;
    Types types = Types.instance(javacEnv.getContext());

    return types.lub(t1, t2);
  }

  /**
   * Returns the greatest lower bound of {@code tm1} and {@code tm2}.
   *
   * @param processingEnv the processing environment
   * @param tm1 a type
   * @param tm2 a type
   * @return the greatest lower bound of {@code tm1} and {@code tm2}
   */
  public static TypeMirror glb(
      ProcessingEnvironment processingEnv, TypeMirror tm1, TypeMirror tm2) {
    Type t1 = TypeAnnotationUtils.unannotatedType(tm1);
    Type t2 = TypeAnnotationUtils.unannotatedType(tm2);
    JavacProcessingEnvironment javacEnv = (JavacProcessingEnvironment) processingEnv;
    Types types = Types.instance(javacEnv.getContext());

    return types.glb(t1, t2);
  }

  /**
   * If a mapping, theta, for {@code invocation} doesn't exist, creates it by:
   *
   * <p>Creates inference variables for the type parameters to {@code executableType} for a
   * particular {@code invocation}. Initializes the bounds of the variables. Returns a mapping from
   * type variables to newly created variables.
   *
   * <p>Otherwise, returns the previously created mapping.
   *
   * @param invocation method or constructor invocation
   * @param executableType type of generic method
   * @param context Java8InferenceContext
   * @return a mapping of the type variables of {@code executableType} to inference variables
   */
  public Theta createThetaForInvocation(
      ExpressionTree invocation,
      AbstractExecutableType executableType,
      Java8InferenceContext context) {
    if (context.maps.containsKey(invocation)) {
      return context.maps.get(invocation);
    }
    Theta map = new Theta();

    // Create inference variables for the type parameters to executableType

    for (AnnotatedTypeVariable pl : executableType.getAnnotatedTypeVariables()) {
      @SuppressWarnings("interning:interned.object.creation") // no equal variable is created
      Variable al = new @Interned Variable(pl, pl.getUnderlyingType(), invocation, context, map);
      map.put(pl.getUnderlyingType(), al);
    }
    if (TreeUtils.isDiamondTree(invocation)) {
      // If the invocation is a diamondTree, such as new List<>(...), then create variables
      // for the class type parameters, too.
      Element classEle =
          ElementUtils.enclosingTypeElement(TreeUtils.elementFromUse((NewClassTree) invocation));
      assert classEle != null : "@AssumeAssertion(nullness): a constructor is in a class";
      if (classEle.getSimpleName().contentEquals("")) {
        classEle =
            ((DeclaredType) TreeUtils.typeOf(((NewClassTree) invocation).getIdentifier()))
                .asElement();
      }
      DeclaredType classTypeMirror = (DeclaredType) classEle.asType();

      AnnotatedDeclaredType classType =
          (AnnotatedDeclaredType) typeFactory.getAnnotatedType(classEle);

      Iterator<AnnotatedTypeMirror> iter = classType.getTypeArguments().iterator();

      for (TypeMirror typeMirror : classTypeMirror.getTypeArguments()) {
        if (typeMirror.getKind() != TypeKind.TYPEVAR) {
          throw new BugInCF("Expected type variable, found: %s", typeMirror);
        }
        TypeVariable pl = (TypeVariable) typeMirror;
        AnnotatedTypeVariable atv = (AnnotatedTypeVariable) iter.next();
        @SuppressWarnings("interning:interned.object.creation") // no equal variable is created
        Variable al = new @Interned Variable(atv, pl, invocation, context, map);
        map.put(pl, al);
      }
    }

    // Initialize variable bounds.
    for (Variable v : map.values()) {
      v.initialBounds(map);
    }
    context.maps.put(invocation, map);
    return map;
  }

  /**
   * If a mapping, theta, for {@code memRef} doesn't exist, creates it by:
   *
   * <p>Creates inference variables for the type parameters to {@code compileTimeDecl} for a
   * particular method reference. Initializes the bounds of the variables. Returns a mapping from
   * type variables to newly created variables.
   *
   * <p>Otherwise, returns the previously created mapping.
   *
   * @param memRef method reference tree
   * @param compileTimeDecl type of generic method
   * @param p1 the first parameter type of the function type of the target type of {@code memRef},
   *     which acts as the target reference of the invocation; or null if it is not known. It is
   *     used only to determine the type to search when {@code ReferenceType} is raw.
   * @param context Java8InferenceContext
   * @return a mapping of the type variables of {@code compileTimeDecl} to inference variables
   */
  public Theta createThetaForMethodReference(
      MemberReferenceTree memRef,
      CompileTimeDeclarationType compileTimeDecl,
      @Nullable AbstractType p1,
      Java8InferenceContext context) {
    if (context.maps.containsKey(memRef)) {
      return context.maps.get(memRef);
    }

    Theta map = new Theta();
    TypeMirror preColonTreeType = TreeUtils.typeOf(memRef.getQualifierExpression());
    List<Variable> classTypeArgVars = new ArrayList<>();
    if (TreeUtils.isDiamondMemberReference(memRef) || TreeUtils.isRawTypedMemberReference(memRef)) {
      // If memRef is a constructor or method of a generic class whose type argument isn't
      // specified such as HashSet::new or HashSet::put
      // then add variables for the type arguments to the class.
      TypeElement classEle = (TypeElement) ((Type) preColonTreeType).asElement();
      DeclaredType classTypeMirror = (DeclaredType) classEle.asType();

      AnnotatedDeclaredType classType =
          (AnnotatedDeclaredType) typeFactory.getAnnotatedType(classTypeMirror.asElement());
      createVariables(classTypeMirror, classType, memRef, context, map, classTypeArgVars);
    }

    // Create inference variables for the type parameters to compileTimeDecl
    if (memRef.getTypeArguments() == null && compileTimeDecl.hasTypeVariables()) {
      Iterator<? extends AnnotatedTypeVariable> iter1 =
          compileTimeDecl.getAnnotatedTypeVariables().iterator();
      for (TypeVariable pl : compileTimeDecl.getTypeVariables()) {
        @SuppressWarnings("interning:interned.object.creation") // no equal variable is created
        Variable al = new @Interned Variable(iter1.next(), pl, memRef, context, map);
        map.put(pl, al);
      }
    }
    for (Variable v : map.values()) {
      v.initialBounds(map);
    }

    // For a method reference of the form `ReferenceType :: Identifier` where ReferenceType is raw,
    // and p1 is non-null. (p1 is the first parameter type of the function type of the target type
    // of {@code memRef}.)
    // If ReferenceType is a super type of p1, then the type arguments to ReferenceType are not
    // inferred, but rather taken from the capture of (p1 as the super type ReferenceType).
    AnnotatedTypeMirror capturedSupertype = getCapturedSupertype(memRef, p1);
    if (capturedSupertype != null) {
      List<AnnotatedTypeMirror> capturedSupertypeArgs = new ArrayList<>();
      addCapturedTypeArguments((AnnotatedDeclaredType) capturedSupertype, capturedSupertypeArgs);
      if (capturedSupertypeArgs.size() != classTypeArgVars.size()) {
        throw new BugInCF(
            "Captured supertype %s has %d type arguments, but %d inference variables were created"
                + " for the class's type parameters of %s",
            capturedSupertype, capturedSupertypeArgs.size(), classTypeArgVars.size(), memRef);
      }
      // The class's type arguments are not inferred: JLS 15.13.1 fixes them to those of the
      // captured supertype.
      for (int i = 0; i < classTypeArgVars.size(); i++) {
        ProperType typeArg = new ProperType(capturedSupertypeArgs.get(i), context);
        Variable variable = classTypeArgVars.get(i);
        variable.getBounds().addBound(null, VariableBounds.BoundKind.EQUAL, typeArg);
      }
    }
    context.maps.put(memRef, map);
    return map;
  }

  /**
   * If a mapping, theta, for {@code lambda} doesn't exist, creates it by:
   *
   * <p>Creates inference variables for the type parameters to the functional interface of the
   * lambda. Initializes the bounds of the variables. Returns a mapping from type variables to newly
   * created variables.
   *
   * <p>Otherwise, returns the previously created mapping.
   *
   * @param lambda lambda expression tree
   * @param functionalInterface functional interface of the lambda
   * @return a mapping of the type variables of {@code functionalInterface} to inference variables
   */
  public Theta createThetaForLambda(LambdaExpressionTree lambda, AbstractType functionalInterface) {
    if (context.maps.containsKey(lambda)) {
      return context.maps.get(lambda);
    }
    TypeElement typeEle =
        (TypeElement) ((DeclaredType) functionalInterface.getJavaType()).asElement();
    AnnotatedDeclaredType classType = typeFactory.getAnnotatedType(typeEle);

    Iterator<AnnotatedTypeMirror> iter = classType.getTypeArguments().iterator();
    Theta map = new Theta();
    for (TypeParameterElement param : typeEle.getTypeParameters()) {
      TypeVariable typeVar = (TypeVariable) param.asType();
      AnnotatedTypeVariable atv = (AnnotatedTypeVariable) iter.next();
      @SuppressWarnings("interning:interned.object.creation") // no equal variable is created
      Variable ai = new @Interned Variable(atv, typeVar, lambda, context, map);
      map.put(typeVar, ai);
    }
    for (Variable v : map.values()) {
      v.initialBounds(map);
    }
    context.maps.put(lambda, map);
    return map;
  }

  /**
   * Creates capture variables for variables introduced by a capture bound. The new variables
   * correspond to the type parameters of {@code capturedType}.
   *
   * @param tree invocation tree that created the capture bound
   * @param capturedType type that should be captured
   * @return a mapping of the type variables of {@code capturedType} to capture inference variables
   */
  public Theta createThetaForCapture(ExpressionTree tree, AbstractType capturedType) {
    // Don't save this theta, because there is also a noncapture theta for this tree.
    DeclaredType underlying = (DeclaredType) capturedType.getJavaType();
    TypeElement ele = TypesUtils.getTypeElement(underlying);
    assert ele != null : "@AssumeAssertion(nullness): underlying is a declared type";
    AnnotatedDeclaredType classType = typeFactory.getAnnotatedType(ele);
    Iterator<AnnotatedTypeMirror> iter = classType.getTypeArguments().iterator();
    Theta map = new Theta();
    for (TypeParameterElement pEle : ele.getTypeParameters()) {
      TypeVariable pl = (TypeVariable) pEle.asType();
      AnnotatedTypeVariable atv = (AnnotatedTypeVariable) iter.next();
      @SuppressWarnings("interning:interned.object.creation") // equals is reference equality
      CaptureVariable al = new @Interned CaptureVariable(atv, pl, tree, context, map);
      map.put(pl, al);
    }
    for (Variable v : map.values()) {
      v.initialBounds(map);
    }
    return map;
  }

  /**
   * Returns the type of the method or constructor invocation adapted to its arguments. This type
   * might include inference variables.
   *
   * @param invocation method or constructor invocation
   * @return the type of the method or constructor invocation adapted to its arguments
   */
  public AbstractExecutableType getTypeOfMethodAdaptedToUse(ExpressionTree invocation) {
    AnnotatedExecutableType executableType;
    if (invocation instanceof MethodInvocationTree mit) {
      executableType = typeFactory.methodFromUseWithoutTypeArgInference(mit).executableType();
    } else {
      executableType =
          typeFactory
              .constructorFromUseWithoutTypeArgInference((NewClassTree) invocation)
              .executableType();
    }
    return new AbstractInvocationType(
        executableType, getTypeOfMethodAdaptedToUse(invocation, context), invocation, context);
  }

  /**
   * Returns the compile-time declaration of the method reference that is the method to which the
   * expression refers. See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-15.html#jls-15.13.1">JLS section
   * 15.13.1</a> for a complete definition.
   *
   * <p>The type of a member reference is a functional interface. The function type of a member
   * reference is the type of the single abstract method declared by the functional interface. The
   * compile-time declaration type is the type of the actual method referenced by the method
   * reference, i.e., the method that is actually being referenced.
   *
   * <p>For example,
   *
   * <pre>{@code
   * static class MyClass {
   *   String field;
   *   public static int compareByField(MyClass a, MyClass b) { ... }
   * }
   * Comparator<MyClass> func = MyClass::compareByField;
   * }</pre>
   *
   * <p>The function type is {@code compare(Comparator<MyClass> this, MyClass o1, MyClass o2)}
   * whereas the compile-time declaration type is {@code compareByField(MyClass a, MyClass b)}.
   *
   * @param memRef method reference tree
   * @return the compile-time declaration of the method reference
   */
  public CompileTimeDeclarationType compileTimeDeclarationType(MemberReferenceTree memRef) {
    // The tree before :: is an expression or type use.
    final ExpressionTree preColonTree = memRef.getQualifierExpression();
    final MemberReferenceKind memRefKind = MemberReferenceKind.getMemberReferenceKind(memRef);
    AnnotatedTypeMirror enclosingType;

    if (memRef.getMode() == ReferenceMode.NEW) {
      enclosingType = typeFactory.getAnnotatedTypeFromTypeTree(preColonTree);
      if (TreeUtils.isDiamondMemberReference(memRef)) {
        // The member reference is HashMap::new so the type arguments for HashMap must be
        // inferred.
        // So use the type declared type.
        TypeElement typeEle = TypesUtils.getTypeElement(enclosingType.getUnderlyingType());
        assert typeEle != null : "@AssumeAssertion(nullness): enclosingType is a declared type";
        enclosingType = typeFactory.getAnnotatedType(typeEle);
      }
    } else if (memRefKind == MemberReferenceKind.UNBOUND) {
      enclosingType = typeFactory.getAnnotatedTypeFromTypeTree(preColonTree);
      if (enclosingType.getKind() == TypeKind.DECLARED
          && ((AnnotatedDeclaredType) enclosingType).isUnderlyingTypeRaw()) {
        // Use the declared type, whose type arguments are the class's own type parameters.
        // createThetaForMethodReference maps each of them either to the corresponding type
        // argument of the JLS 15.13.1 type to search, or, if there is none, to an inference
        // variable.
        TypeElement typeEle = TypesUtils.getTypeElement(enclosingType.getUnderlyingType());
        assert typeEle != null : "@AssumeAssertion(nullness): enclosingType is a declared type";
        enclosingType = typeFactory.getAnnotatedType(typeEle);
      }
    } else if (memRefKind == MemberReferenceKind.STATIC) {
      // The tree before :: is a type tree.
      enclosingType = typeFactory.getAnnotatedTypeFromTypeTree(preColonTree);
    } else { // memRefKind == MemberReferenceKind.BOUND
      // The tree before :: is an expression.
      enclosingType = typeFactory.getAnnotatedType(preColonTree);
    }

    // The ::method element, see JLS 15.13.1 Compile-Time Declaration of a Method Reference
    ExecutableElement compileTimeDeclaration =
        (ExecutableElement) TreeUtils.elementFromTree(memRef);
    assert compileTimeDeclaration != null
        : "@AssumeAssertion(nullness): javac resolved the method reference";

    if (enclosingType.getKind() == TypeKind.DECLARED) {
      enclosingType = AbstractType.makeGround((AnnotatedDeclaredType) enclosingType, typeFactory);
    }
    // The type of the compileTimeDeclaration if it were invoked with a receiver expression
    // of type {@code type}
    AnnotatedExecutableType compileTimeType =
        typeFactory
            .methodFromUseWithoutTypeArgInference(memRef, compileTimeDeclaration, enclosingType)
            .executableType();

    if (enclosingType.getKind() == TypeKind.DECLARED && memRefKind.isUnbound()) {
      // If compileTimeDeclaration is declared in a super class, then the receiver type is changed
      // to that super type. For method references, it should remain the given enclosing type.
      compileTimeType.setReceiverType((AnnotatedDeclaredType) enclosingType);
    }

    return new CompileTimeDeclarationType(
        compileTimeType, compileTimeType.getUnderlyingType(), memRef, enclosingType, context);
  }

  /**
   * Two types viewed as their least upper bound.
   *
   * @param aAsSuper the first type, viewed as the least upper bound of the two types
   * @param bAsSuper the second type, viewed as the least upper bound of the two types
   */
  public record ParameterizedSupers(AbstractType aAsSuper, AbstractType bAsSuper) {}

  /**
   * Returns {@code a} as the least upper bound of {@code a} and {@code b}, and {@code b} as the
   * least upper bound of {@code a} and {@code b}. Returns null if that least upper bound is not a
   * parameterized type or if either {@code a} or {@code b} has no supertype that is the same class
   * as that least upper bound.
   *
   * @param a type
   * @param b type
   * @return {@code a} and {@code b}, each as the least upper bound of {@code a} and {@code b}, or
   *     null
   */
  public @Nullable ParameterizedSupers getParameterizedSupers(AbstractType a, AbstractType b) {
    TypeMirror aTypeMirror = a.getJavaType();
    TypeMirror bTypeMirror = b.getJavaType();
    // com.sun.tools.javac.comp.Infer#getParameterizedSupers
    TypeMirror lubResult = lub(context.env, aTypeMirror, bTypeMirror);
    if (!TypesUtils.isParameterizedType(lubResult) || lubResult.getKind() == TypeKind.ARRAY) {
      return null;
    }

    Type asSuperOfA = context.types.asSuper((Type) aTypeMirror, ((Type) lubResult).asElement());
    Type asSuperOfB = context.types.asSuper((Type) bTypeMirror, ((Type) lubResult).asElement());
    if (asSuperOfA == null || asSuperOfB == null) {
      return null;
    }

    AbstractType aAsSuper = a.asSuper(asSuperOfA);
    AbstractType bAsSuper = b.asSuper(asSuperOfB);
    if (aAsSuper == null || bAsSuper == null) {
      return null;
    }

    return new ParameterizedSupers(aAsSuper, bAsSuper);
  }

  /**
   * Returns the type of {@code element} using the type variable to inference variable mapping,
   * {@code map}.
   *
   * @param element some element
   * @param map type parameter to inference variables to use
   * @return the type of {@code element}
   */
  public AbstractType getTypeOfElement(Element element, Theta map) {
    AnnotatedTypeMirror atm = typeFactory.getAnnotatedType(element).asUse();
    return InferenceType.create(atm, map, context);
  }

  /**
   * Returns the type of {@code pEle} using the type variable to inference variable mapping, {@code
   * map}.
   *
   * @param pEle some element
   * @param map type parameter to inference variables to use
   * @return the type of {@code pEle}
   */
  public AbstractType getTypeOfBound(TypeParameterElement pEle, Theta map) {
    AnnotatedTypeVariable atm = (AnnotatedTypeVariable) typeFactory.getAnnotatedType(pEle);
    return InferenceType.create(atm.getUpperBound(), map, context);
  }

  /**
   * Returns the proper type for Object.
   *
   * @return the proper type for Object
   */
  public ProperType getObject() {
    TypeMirror objectTypeMirror =
        TypesUtils.typeFromClass(Object.class, context.modelTypes, context.env.getElementUtils());
    AnnotatedTypeMirror object =
        AnnotatedTypeMirror.createType(objectTypeMirror, typeFactory, false);
    object.addMissingAnnotations(typeFactory.getQualifierHierarchy().getTopAnnotations());
    return new ProperType(object, context);
  }

  /**
   * Returns the least upper bounds of {@code properTypes}, or null if {@code properTypes} is empty.
   *
   * <p>The result might share its {@link AnnotatedTypeMirror} with an element of {@code
   * properTypes}; in particular, it does when {@code properTypes} has one element. A caller must
   * not mutate the result's annotated type in place, because an element of {@code properTypes}
   * might be stored in a hash set of bounds, whose hash code would change.
   *
   * @param properTypes types to lub
   * @return the least upper bounds of {@code properTypes}, or null
   */
  public @Nullable ProperType lub(Set<ProperType> properTypes) {
    if (properTypes.isEmpty()) {
      return null;
    }
    if (properTypes.size() == 1) {
      // Return the type itself, which keeps any record of its ignored positions; see
      // ProperType#origin.
      return properTypes.iterator().next();
    }

    QualifierHierarchy qh = typeFactory.getQualifierHierarchy();
    Iterator<ProperType> iter = properTypes.iterator();
    // Each input is brought up to date before it is used, so that a result that keeps an input's
    // origin (see #withOriginOfEither) is also up to date; see #upToDate.
    ProperType first = upToDate(iter.next());
    TypeMirror lubTM = first.getJavaType();
    // The least upper bound so far, as a type, so that its ignored positions can be found; see
    // IgnoredAnnotations#replaceIgnoredForLubOrGlb.
    ProperType lubSoFar = first;
    boolean ignoreAnnotations = first.ignoreAnnotations;
    while (iter.hasNext()) {
      ProperType properType = upToDate(iter.next());
      lubTM = lub(context.env, lubTM, properType.getJavaType());
      ReplacedTypes combined =
          IgnoredAnnotations.replaceIgnoredForLubOrGlb(
              lubSoFar, properType, lubTM, qh, context.modelTypes);
      AnnotatedTypeMirror lubSoFarATM = combined.type1();
      AnnotatedTypeMirror atm = combined.type2();
      AnnotatedTypeMirror lubATM;
      if (properType.ignoreAnnotations == ignoreAnnotations) {
        lubATM = AnnotatedTypes.leastUpperBound(typeFactory, lubSoFarATM, atm, lubTM);
      } else if (properType.ignoreAnnotations) {
        // The primary annotations of `atm` are ignored, but not those of `lubSoFarATM`.  Make the
        // primary annotations of `atm` bottom, so that they don't change the lub.
        AnnotatedTypeMirror atmWithBottomPrimary = atm.deepCopy();
        atmWithBottomPrimary.replaceAnnotations(qh.getBottomAnnotations());
        lubATM =
            AnnotatedTypes.leastUpperBound(typeFactory, lubSoFarATM, atmWithBottomPrimary, lubTM);
      } else {
        assert ignoreAnnotations;
        // The primary annotations of `lubSoFarATM` are ignored, but not those of `atm`.  Make the
        // primary annotations of `lubSoFarATM` bottom, so that they don't change the lub.
        AnnotatedTypeMirror lubSoFarATMWithBottomPrimary = lubSoFarATM.deepCopy();
        lubSoFarATMWithBottomPrimary.replaceAnnotations(qh.getBottomAnnotations());
        lubATM =
            AnnotatedTypes.leastUpperBound(typeFactory, lubSoFarATMWithBottomPrimary, atm, lubTM);
      }
      // The primary annotations of a type that ignores annotations put no constraint on the
      // result, so the result ignores annotations only if every type does.  This is the same
      // rule as in `glb`.
      ignoreAnnotations = ignoreAnnotations && properType.ignoreAnnotations;
      // If an input has an origin (see ProperType#origin), and the result has that input's Java
      // type and differs from it only in the primary annotations and at the input's ignored
      // positions, and those positions are still ignored, then the result gets the input's origin.
      // The result's ignored positions have the annotations of the other input's ignored positions,
      // and instantiations are applied to them again when the instantiations that ignore
      // annotations change.  A result that differs from the input elsewhere cannot get its origin,
      // because a type with an origin computes its parts from the origin.  Keeping the origin in
      // `lubSoFar` lets the next input's annotations replace those at its ignored positions, as in
      // `glb`.  The candidates are the inputs projected to the class of the result, so that, for
      // example, the lub `Parent<String>` of `Left<String>` and `Right<String>` keeps the ignored
      // positions that both inputs have in `Parent<String>`.
      ProperType lubSoFarAsSuper = asSuperIfProper(lubSoFar, lubTM);
      ProperType properTypeAsSuper = asSuperIfProper(properType, lubTM);
      List<ProperType> inputs = Arrays.asList(lubSoFarAsSuper, properTypeAsSuper);
      ProperType withOrigin =
          withOriginOfEither(
              lubSoFarAsSuper, properTypeAsSuper, inputs, lubTM, lubATM, ignoreAnnotations);
      lubSoFar =
          withOrigin != null ? withOrigin : new ProperType(lubATM, context, ignoreAnnotations);
    }
    return lubSoFar;
  }

  /**
   * Returns the supertype of {@code type} whose class is that of {@code superType} (see {@link
   * IgnoredAnnotations#asSuper}), or {@code type} itself if there is none. If {@code type} has an
   * origin (see {@link ProperType#getOrigin}), then the supertype is computed from it (see {@link
   * ProperType#asSuper}), so it has the ignored positions of {@code type} that it contains.
   *
   * @param type a proper type
   * @param superType a type; need not be a supertype of {@code type}
   * @return the supertype of {@code type} whose class is that of {@code superType}, or {@code type}
   */
  private ProperType asSuperIfProper(ProperType type, TypeMirror superType) {
    AbstractType asSuper = IgnoredAnnotations.asSuper(type, superType, context.modelTypes);
    return asSuper instanceof ProperType properAsSuper ? properAsSuper : type;
  }

  /**
   * Returns {@code type} brought up to date with the current instantiations: if it has an origin
   * (see {@link ProperType#getOrigin}), the result of {@link AbstractType#applyInstantiations} on
   * it, and otherwise {@code type} itself.
   *
   * <p>{@link IgnoredAnnotations#replaceIgnoredForLubOrGlb} computes the annotated types that a
   * least upper bound or greatest lower bound combines from the up-to-date inputs. A result that
   * keeps the origin of an input that is out of date would be made from those annotated types but
   * would record that it is out of date, so reading a part of it would recompute that part from its
   * origin and lose the combined annotations.
   *
   * @param type an input to a least upper bound or greatest lower bound computation
   * @return {@code type} brought up to date
   */
  private static AbstractType upToDate(AbstractType type) {
    return type.getOrigin() != null ? type.applyInstantiations() : type;
  }

  /**
   * Returns {@code type} brought up to date with the current instantiations; see {@link
   * #upToDate(AbstractType)}.
   *
   * @param type an input to a least upper bound computation
   * @return {@code type} brought up to date
   */
  private static ProperType upToDate(ProperType type) {
    // ProperType#applyInstantiations always returns a proper type.
    return (ProperType) upToDate((AbstractType) type);
  }

  /**
   * Returns a copy of {@code a} or of {@code b} whose annotated type is {@code atm} and that keeps
   * the origin of the input it copies; see {@link #withOriginOf}. Returns null if neither can be
   * copied.
   *
   * <p>If both can be copied, prefers an input whose annotated type already equals {@code atm}
   * apart from the primary annotations, including at its ignored positions. When both inputs have
   * an ignored position at the same place, the result's annotations there are the least upper bound
   * (or greatest lower bound) of those of the inputs. Applying instantiations to the origin of the
   * preferred input reproduces them, whereas applying instantiations to the origin of the other
   * input would replace them by that input's annotations. This makes the result independent of the
   * order of {@code a} and {@code b} whenever one of them has the annotations of the result.
   *
   * <p>TODO: The result still depends on the instantiations of only one input. When those that
   * ignore annotations are replaced (see Resolution#resolveIgnoredAnnotations), a position that is
   * an ignored position of both inputs gets the new instantiation from the preferred input only.
   * Fixing this requires an origin that combines the ignored positions of several inputs.
   *
   * @param a an input to a least upper bound or greatest lower bound computation
   * @param b the other input to that computation
   * @param inputs all the inputs to that computation, namely {@code a} and {@code b}
   * @param javaType the Java type of the result of that computation
   * @param atm the annotated type of the result of that computation
   * @param ignoreAnnotations true if the primary annotations of the result should be ignored
   * @return a copy of {@code a} or of {@code b} whose annotated type is {@code atm}, or null
   */
  private @Nullable ProperType withOriginOfEither(
      AbstractType a,
      AbstractType b,
      Collection<? extends AbstractType> inputs,
      TypeMirror javaType,
      AnnotatedTypeMirror atm,
      boolean ignoreAnnotations) {
    ProperType fromA = withOriginOf(a, inputs, javaType, atm, ignoreAnnotations);
    ProperType fromB = withOriginOf(b, inputs, javaType, atm, ignoreAnnotations);
    if (fromA != null && fromB != null) {
      // withOriginOf returns non-null only for a proper type.
      if (!differsOnlyInPrimaryAnnotations((ProperType) a, atm)
          && differsOnlyInPrimaryAnnotations((ProperType) b, atm)) {
        return fromB;
      }
      // If neither input has the annotations of the result, then the origin of `a` does not
      // reproduce them.  The result still has them, and its parts do too as long as no
      // instantiation changes (see ProperType#withAnnotationsOf).
      return fromA;
    }
    return fromA != null ? fromA : fromB;
  }

  /**
   * Returns true if {@code atm} has the same annotations as {@code properType} everywhere except in
   * the primary annotations. Unlike {@link #differsOnlyInPrimaryOrIgnoredAnnotations}, this
   * compares the annotations at the ignored positions of {@code properType} too.
   *
   * @param properType a proper type
   * @param atm an annotated type with the same Java type as {@code properType}
   * @return true if {@code atm} differs from {@code properType} only in the primary annotations
   */
  private boolean differsOnlyInPrimaryAnnotations(ProperType properType, AnnotatedTypeMirror atm) {
    AnnotatedTypeMirror samePrimaryAnnotations = properType.getAnnotatedType().deepCopy();
    IgnoredAnnotations.copyPrimaryAnnotations(
        atm, samePrimaryAnnotations, typeFactory.getQualifierHierarchy());
    // Compare the enclosing types too, which the type hierarchy does not.
    return context.areMutualSubtypesIncludingEnclosingTypes(samePrimaryAnnotations, atm);
  }

  /**
   * Returns a copy of {@code type} whose annotated type is {@code atm}, if all of these hold:
   *
   * <ul>
   *   <li>{@code type} is a proper type with an origin (see {@link ProperType#getOrigin}),
   *   <li>{@code type}'s Java type is {@code javaType},
   *   <li>{@code atm} differs from {@code type} only in the primary annotations and at the ignored
   *       positions of {@code type}, and
   *   <li>no ignored position of {@code type} corresponds to a position of another of {@code
   *       inputs} that is not an ignored position (see {@link
   *       IgnoredAnnotations#ignoredPositionsStayIgnored}).
   * </ul>
   *
   * The copy keeps the origin. Otherwise, returns null; that is normal and not an error, and it is
   * the usual case, because most types have no origin.
   *
   * @param type an input to a least upper bound or greatest lower bound computation
   * @param inputs all the inputs to that computation, including {@code type}
   * @param javaType the Java type of the result of that computation
   * @param atm the annotated type of the result of that computation
   * @param ignoreAnnotations true if the primary annotations of the result should be ignored
   * @return a copy of {@code type} whose annotated type is {@code atm}, or null
   */
  private @Nullable ProperType withOriginOf(
      @FindDistinct AbstractType type,
      Collection<? extends AbstractType> inputs,
      TypeMirror javaType,
      AnnotatedTypeMirror atm,
      boolean ignoreAnnotations) {
    if (!(type instanceof ProperType properType)
        || properType.getOrigin() == null
        || !context.types.isSameType((Type) properType.getJavaType(), (Type) javaType)
        || !differsOnlyInPrimaryOrIgnoredAnnotations(properType, atm)) {
      return null;
    }
    // At an ignored position of `type` where another input has annotations that are not ignored,
    // the result has those annotations, so the position is no longer ignored.  Keeping the origin
    // would make later comparisons ignore those annotations, and applying instantiations again
    // would overwrite them.  TODO: Keep the origin at the positions that are still ignored, rather
    // than discarding it, when the ignored positions of each input include some that are not
    // ignored positions of another input.
    //
    // When a position is an ignored position of another input too, keeping the origin of `type`
    // alone makes the position depend on the instantiation from `type` only.  #withOriginOfEither
    // chooses the input whose origin gives the right annotations now; see the TODO there.
    // Discarding the origin in that case would be wrong: the ignored positions would become real
    // annotations, and would not be updated when Resolution#resolveIgnoredAnnotations replaces the
    // instantiations that ignore annotations.
    for (AbstractType other : inputs) {
      boolean isType = other == type;
      if (isType) {
        continue;
      }
      if (!IgnoredAnnotations.ignoredPositionsStayIgnored(
          properType, other, javaType, typeFactory.getQualifierHierarchy(), context.modelTypes)) {
        return null;
      }
    }
    return properType.withAnnotatedType(atm, ignoreAnnotations);
  }

  /**
   * Returns true if {@code atm} has the same annotations as {@code properType} everywhere except in
   * the primary annotations and at the ignored positions of {@code properType}; see {@link
   * ProperType#getOrigin}.
   *
   * @param properType a type with an origin
   * @param atm an annotated type with the same Java type as {@code properType}
   * @return true if {@code atm} differs from {@code properType} only in the primary annotations and
   *     at ignored positions
   */
  private boolean differsOnlyInPrimaryOrIgnoredAnnotations(
      ProperType properType, AnnotatedTypeMirror atm) {
    AnnotatedTypeMirror samePrimaryAnnotations = properType.getAnnotatedType().deepCopy();
    IgnoredAnnotations.copyPrimaryAnnotations(
        atm, samePrimaryAnnotations, typeFactory.getQualifierHierarchy());
    ReplacedTypes compared =
        IgnoredAnnotations.replaceIgnoredForEquality(
            properType.withAnnotatedType(samePrimaryAnnotations, false),
            new ProperType(atm, context),
            typeFactory.getQualifierHierarchy(),
            context.modelTypes);
    // Compare the enclosing types too, which the type hierarchy does not.  Otherwise, an origin
    // could be kept that, when instantiations are applied again, would replace the annotations of
    // an enclosing type of the result by those of `properType`.
    return context.areMutualSubtypesIncludingEnclosingTypes(compared.type1(), compared.type2());
  }

  /**
   * Returns the greatest lower bound of {@code abstractTypes}, or null if {@code abstractTypes} is
   * empty.
   *
   * <p>As with {@link #lub(Set)}, the result might share its {@link AnnotatedTypeMirror} with an
   * element of {@code abstractTypes} -- it returns the element itself when {@code abstractTypes}
   * has one element -- so a caller must not mutate the result's annotated type in place.
   *
   * @param abstractTypes types to glb
   * @return the greatest lower bound of {@code abstractTypes}, or null
   */
  public @Nullable AbstractType glb(Set<AbstractType> abstractTypes) {
    AbstractType glb = null;
    for (AbstractType abstractType : abstractTypes) {
      glb = (glb == null) ? abstractType : glb(glb, abstractType);
    }
    return glb;
  }

  /**
   * Returns the greatest lower bound of {@code a} and {@code b}. The result ignores annotations
   * (see {@link AbstractType#ignoreAnnotations}) only if both {@code a} and {@code b} do.
   *
   * @param a type to glb
   * @param b type to glb
   * @return the greatest lower bound of {@code a} and {@code b}
   */
  public AbstractType glb(AbstractType a, AbstractType b) {
    // As in `lub`, use the up-to-date inputs throughout; see #upToDate.
    a = upToDate(a);
    b = upToDate(b);
    Type aJavaType = (Type) a.getJavaType();
    Type bJavaType = (Type) b.getJavaType();
    TypeMirror glb = TypesUtils.greatestLowerBound(aJavaType, bJavaType, context.env);

    // The annotations of an ignored position put no constraint on the result, so they are replaced
    // by those at the corresponding position of the other type; see
    // IgnoredAnnotations#replaceIgnoredForLubOrGlb.  This matters even if `a` and `b` are of
    // different classes, one a subclass of the other, such as `ArrayList<T>` and
    // `List<@NonNull String>`: AnnotatedTypes#annotatedGLB takes all but the primary annotations
    // from the subclass type only (here `ArrayList<T>`), so an ignored position of that one would
    // otherwise discard the corresponding annotations of the other, and the result would not be a
    // subtype of the other.  Then, because that position is no longer ignored, #withOriginOf does
    // not keep the origin of `a`.  Nothing is replaced if the classes are unrelated.
    ReplacedTypes combined =
        IgnoredAnnotations.replaceIgnoredForLubOrGlb(
            a, b, glb, typeFactory.getQualifierHierarchy(), context.modelTypes);
    AnnotatedTypeMirror aAtm = combined.type1();
    AnnotatedTypeMirror bAtm = combined.type2();
    AnnotatedTypeMirror glbATM = AnnotatedTypes.annotatedGLB(typeFactory, aAtm, bAtm);
    if (glb.getKind() == TypeKind.ERROR) {
      // Javac cannot express the greatest lower bound; this happens for two type variables whose
      // bounds are mutually recursive.  AnnotatedTypes#annotatedGLB falls back to one of its
      // arguments, so use that same type here, to keep `glbATM` and `glb` consistent.
      glb = glbATM.getUnderlyingType();
    }
    if (a.ignoreAnnotations != b.ignoreAnnotations) {
      @SuppressWarnings("interning:not.interned") // Checking for exact object.
      boolean glbIsArgument = glbATM == aAtm || glbATM == bAtm;
      if (glbIsArgument) {
        // `AnnotatedTypes#annotatedGLB` returned one of its arguments, whose annotated type may be
        // stored in a hash set of bounds.  Replacing annotations in place would change that bound's
        // hash code while it is in the set, so copy before mutating.
        glbATM = glbATM.deepCopy();
      }
      if (a.ignoreAnnotations) {
        glbATM.replaceAnnotations(bAtm.getPrimaryAnnotations());
      } else {
        glbATM.replaceAnnotations(aAtm.getPrimaryAnnotations());
      }
    }
    // The annotations of a type that ignores annotations put no constraint on the result, so the
    // result ignores annotations only if both types do.  This is the same rule as in `lub`.
    boolean ignoreAnnotations = a.ignoreAnnotations && b.ignoreAnnotations;
    // As in `lub`, if an input has an origin (see ProperType#origin), and the result has that
    // input's Java type and differs from it only in the primary annotations and at the input's
    // ignored positions, and those positions are still ignored, then the result gets the input's
    // origin.
    List<AbstractType> inputs = Arrays.asList(a, b);
    ProperType withOrigin = withOriginOfEither(a, b, inputs, glb, glbATM, ignoreAnnotations);
    if (withOrigin != null) {
      return withOrigin;
    }
    if (context.types.isSameType(aJavaType, (Type) glb)) {
      return a.create(glbATM, ignoreAnnotations);
    }

    if (context.types.isSameType(bJavaType, (Type) glb)) {
      return b.create(glbATM, ignoreAnnotations);
    }

    if (a.isInferenceType()) {
      return a.create(glbATM, ignoreAnnotations);
    } else if (b.isInferenceType()) {
      return b.create(glbATM, ignoreAnnotations);
    }

    assert a.isProper() && b.isProper();
    return new ProperType(glbATM, context, ignoreAnnotations);
  }

  /**
   * Returns the proper type for RuntimeException.
   *
   * @return the proper type for RuntimeException
   */
  public ProperType getRuntimeException() {
    AnnotatedTypeMirror runtimeException = typeFactory.getAnnotatedType(RuntimeException.class);
    runtimeException.addMissingAnnotations(typeFactory.getQualifierHierarchy().getTopAnnotations());
    return new ProperType(runtimeException, context);
  }

  /**
   * Creates and returns the set of checked exception constraints for the given lambda or method
   * reference.
   *
   * @param expression a lambda or method reference expression
   * @param targetType the target type of {@code expression}
   * @param map theta
   * @return the set of checked exception constraints for the given lambda or method reference
   */
  public ConstraintSet getCheckedExceptionConstraints(
      ExpressionTree expression, AbstractType targetType, Theta map) {
    ConstraintSet constraintSet = new ConstraintSet();
    ExecutableElement ele = TreeUtils.findFunction(expression, context.env);
    // The types in the function type's throws clause that are not proper types.
    List<UseOfVariable> es = new ArrayList<>();
    List<ProperType> properTypes = new ArrayList<>();

    AnnotatedTypeMirror functionalInterface = targetType.getAnnotatedType();
    if (targetType.isWildcardParameterizedType()) {
      // JLS 9.9: the function type of a wildcard-parameterized functional interface type is the
      // function type of the type's non-wildcard parameterization.
      functionalInterface =
          AbstractType.makeGround((AnnotatedDeclaredType) functionalInterface, context.typeFactory);
    }
    AnnotatedExecutableType functionType =
        AnnotatedTypes.asMemberOf(
            context.modelTypes, context.typeFactory, functionalInterface, ele);

    for (AnnotatedTypeMirror thrownType : functionType.getThrownTypes()) {
      AbstractType ei = InferenceType.create(thrownType, map, context);
      // JLS 18.2.5 uses the proper types and the inference variables among the function type's
      // thrown types.  Every thrown type is one or the other, because no subclass of Throwable is
      // generic (JLS 8.1.2) and because the function type is that of a non-wildcard
      // parameterization; the `isUseOfVariable` test is defensive.
      if (ei.isProper()) {
        properTypes.add((ProperType) ei);
      } else if (ei.isUseOfVariable()) {
        UseOfVariable varEi = (UseOfVariable) ei;
        ProperType instantiation = varEi.getVariable().getInstantiation();
        if (instantiation != null) {
          properTypes.add(instantiation);
        } else {
          es.add(varEi);
        }
      }
    }
    if (es.isEmpty()) {
      return ConstraintSet.TRUE;
    }
    List<ThrownCheckedException> thrownExceptions;
    if (expression instanceof LambdaExpressionTree let) {
      thrownExceptions = CheckedExceptionsUtil.thrownCheckedExceptions(let, context);
    } else {
      List<? extends AnnotatedTypeMirror> thrownTypes =
          compileTimeDeclarationType((MemberReferenceTree) expression)
              .getAnnotatedType()
              .getThrownTypes();
      thrownExceptions = new ArrayList<>(thrownTypes.size());
      for (AnnotatedTypeMirror thrown : thrownTypes) {
        TypeMirror thrownJavaType = thrown.getUnderlyingType();
        if (CheckedExceptionsUtil.isCheckedException(thrownJavaType, context)) {
          thrownExceptions.add(new ThrownCheckedException(thrownJavaType, thrown));
        }
      }
    }

    for (ThrownCheckedException thrownException : thrownExceptions) {
      AnnotatedTypeMirror xiAnnotated = thrownException.annotatedType();
      boolean isSubtypeOfProper = false;
      for (ProperType properType : properTypes) {
        if (context
            .env
            .getTypeUtils()
            .isSubtype(xiAnnotated.getUnderlyingType(), properType.getJavaType())) {
          isSubtypeOfProper = true;
        }
      }
      if (!isSubtypeOfProper) {
        for (UseOfVariable ei : es) {
          constraintSet.add(
              new Typing(
                  "Exception constraint for " + expression,
                  new ProperType(xiAnnotated, context),
                  ei,
                  TypeConstraint.Kind.SUBTYPE));
          ei.setHasThrowsBound(true);
        }
      }
    }

    return constraintSet;
  }

  /**
   * Creates a wildcard using the upper and lower bounds provided.
   *
   * @param lowerBound a proper type or null
   * @param upperBound an abstract type or null
   * @return a wildcard with the provided upper and lower bounds
   */
  public ProperType createWildcard(
      @Nullable ProperType lowerBound, @Nullable AbstractType upperBound) {
    TypeMirror wildcard =
        TypesUtils.createWildcard(
            lowerBound == null ? null : lowerBound.getJavaType(),
            upperBound == null ? null : upperBound.getJavaType(),
            context.env.getTypeUtils());
    AnnotatedWildcardType wildcardAtm =
        (AnnotatedWildcardType) AnnotatedTypeMirror.createType(wildcard, typeFactory, false);
    // Copy the bounds' annotated types, because `setSuperBound` and `setExtendsBound` call
    // `fixupBoundAnnotations`, which replaces annotations in the type that was just installed, and
    // the argument types may be stored in a hash set of bounds, whose hash code would change.
    if (lowerBound != null) {
      wildcardAtm.setSuperBound(lowerBound.getAnnotatedType().deepCopy());
    }
    if (upperBound != null) {
      wildcardAtm.setExtendsBound(upperBound.getAnnotatedType().deepCopy());
    }
    return new ProperType(wildcardAtm, context);
  }

  /**
   * Creates a fresh type variable using the upper and lower bounds provided.
   *
   * <p>This method takes ownership of the annotated types of {@code lowerBound} and {@code
   * upperBound}: it installs them in the fresh type variable and mutates them in place. The caller
   * must not pass a type whose annotated type is shared, such as one that is stored in a hash set
   * of bounds.
   *
   * @param lowerBound a proper type or null
   * @param lowerBoundAnnos annotations to use if {@code lowerBound} is null; a hierarchy in which
   *     it has no annotation gets the default qualifier for an implicit lower bound
   * @param upperBound an abstract type or null
   * @param upperBoundAnnos annotations to use if {@code upperBound} is null; a hierarchy in which
   *     it has no annotation gets the default qualifier for an implicit upper bound
   * @return a fresh type variable with the provided upper and lower bounds
   */
  public AbstractType createFreshTypeVariable(
      @Nullable ProperType lowerBound,
      Set<? extends AnnotationMirror> lowerBoundAnnos,
      @Nullable AbstractType upperBound,
      Set<? extends AnnotationMirror> upperBoundAnnos) {
    TypeMirror freshTypeVariable =
        TypesUtils.freshTypeVariable(
            upperBound == null ? null : upperBound.getJavaType(),
            lowerBound == null ? null : lowerBound.getJavaType(),
            context.env);
    AnnotatedTypeVariable typeVariable =
        (AnnotatedTypeVariable)
            AnnotatedTypeMirror.createType(freshTypeVariable, typeFactory, false);
    // Initialize bounds.
    typeVariable.getUpperBound();
    typeVariable.getLowerBound();
    // These mutate the bounds' annotated types in place (via `setLowerBound`/`setUpperBound`, which
    // call `fixupBoundAnnotations`, and via `addDefaultAnnotations` and
    // `capturedTypeVarSubstitutor.substitute` below), so the caller must own them; see the Javadoc.
    if (lowerBound != null) {
      typeVariable.setLowerBound(lowerBound.getAnnotatedType());
    } else {
      typeVariable.getLowerBound().addAnnotations(lowerBoundAnnos);
    }
    if (upperBound != null) {
      typeVariable.setUpperBound(upperBound.getAnnotatedType());
    } else {
      typeVariable.getUpperBound().addAnnotations(upperBoundAnnos);
    }
    // Each bound of the fresh type variable must have an annotation in every hierarchy; otherwise a
    // later comparison against the bound crashes.  A bound that the caller did not supply is
    // `Object` or the null type, for which the caller's annotations might lack some hierarchies or
    // be empty, so fill in the defaults for the hierarchies that are still missing.
    typeFactory.addDefaultAnnotations(typeVariable);
    context.typeFactory.capturedTypeVarSubstitutor.substitute(
        typeVariable, Collections.singletonMap(typeVariable.getUnderlyingType(), typeVariable));
    AbstractType template = upperBound != null ? upperBound : lowerBound;
    if (template == null) {
      return new ProperType(typeVariable, context);
    }
    return template.create(typeVariable, false);
  }

  /**
   * Returns {@code typeArgs}, in which every use of a variable in {@code variables} has been
   * replaced by the corresponding element of {@code typeArgs}, and every use of a variable in
   * {@code instantiated} has been replaced by its instantiation. An element of {@code typeArgs}
   * might contain another variable that is being resolved at the same time, so the elements of
   * {@code typeArgs} are not final until this substitution has been performed. The instantiation of
   * a variable in {@code instantiated} is a proper type, so it contains no variable in {@code
   * variables} (none of which has an instantiation yet), and it needs no substitution.
   *
   * <p>A use of a variable in {@code variables} is replaced by the element of {@code typeArgs}
   * itself, not a copy, so that recursive bounds share the fresh type variables. Each use of a
   * variable in {@code instantiated} is replaced by its own copy of the instantiation, with the
   * use's primary annotations, if any, as {@link TypeVariableSubstitutor#substitute} does.
   *
   * <p>{@code typeArgs} and {@code variables} are parallel lists: {@code typeArgs.get(i)} is the
   * instantiation of {@code variables.get(i)}.
   *
   * @param typeArgs the instantiations of {@code variables}
   * @param variables the variables that {@code typeArgs} instantiates
   * @param instantiated variables, not in {@code variables}, each of which has an instantiation
   * @return {@code typeArgs}, with uses of {@code variables} and {@code instantiated} replaced by
   *     their instantiations
   */
  public List<AbstractType> getSubsTypeArgs(
      List<AbstractType> typeArgs, List<Variable> variables, Collection<Variable> instantiated) {
    // The elements of `typeArgs` are substituted without copying them, so that every use of a
    // variable in `variables` becomes the same object, such as the same fresh captured type
    // variable.
    Map<TypeVariable, AnnotatedTypeMirror> map = new HashMap<>();
    for (int i = 0; i < typeArgs.size(); i++) {
      map.put(variables.get(i).getJavaType(), typeArgs.get(i).getAnnotatedType());
    }
    // The instantiations of the variables in `instantiated` are substituted first.  Each use of a
    // variable in `instantiated` is replaced by its own copy of the instantiation, with the use's
    // primary annotations, if any, replacing the instantiation's (see
    // TypeVariableSubstitutor#substituteTypeVariable), as in UseOfVariable#applyInstantiations.
    // Copying also keeps the substitution from mutating the instantiation.  A use of a variable in
    // `variables` is replaced by the fresh type variable itself, without copying, which keeps the
    // identity links between fresh type variables whose bounds refer to one another.
    Map<TypeVariable, AnnotatedTypeMirror> instantiatedMap = new HashMap<>();
    for (Variable variable : instantiated) {
      ProperType instantiation = variable.getInstantiation();
      assert instantiation != null
          : "@AssumeAssertion(nullness): every variable in `instantiated` has an instantiation";
      instantiatedMap.put(variable.getJavaType(), instantiation.getAnnotatedType());
    }

    // TODO: If the instantiation of a variable contains that same variable, then substitution does
    // not eliminate the variable: the result still contains the variable, because such a recursive
    // type cannot be written as a Java type.
    List<AbstractType> subsTypeArgs = new ArrayList<>();
    for (AbstractType typeArg : typeArgs) {
      AnnotatedTypeMirror type = typeArg.getAnnotatedType();
      AnnotatedTypeMirror subs;
      if (TypesUtils.isCapturedTypeVariable(type.getUnderlyingType())) {
        AnnotatedTypeVariable capTypeVar = (AnnotatedTypeVariable) type;
        AnnotatedTypeMirror upperBound =
            substituteSubsTypeArgs(instantiatedMap, map, capTypeVar.getUpperBound());
        AnnotatedTypeMirror lowerBound =
            substituteSubsTypeArgs(instantiatedMap, map, capTypeVar.getLowerBound());
        capTypeVar.setUpperBound(upperBound);
        capTypeVar.setLowerBound(lowerBound);
        subs = capTypeVar;
      } else {
        subs = substituteSubsTypeArgs(instantiatedMap, map, type);
      }
      subsTypeArgs.add(new ProperType(subs, context));
    }
    return subsTypeArgs;
  }

  /**
   * Returns {@code type} with each use of a type variable in {@code instantiatedMap} replaced by a
   * copy of its value, with the use's primary annotations if it has any, and then each use of a
   * type variable in {@code map} replaced by its value itself. Helper method for {@link
   * #getSubsTypeArgs}.
   *
   * @param instantiatedMap a map from type variables to the types that replace them, which are
   *     copied
   * @param map a map from type variables to the types that replace them, which are not copied
   * @param type the type in which to substitute
   * @return {@code type} with the type variables substituted
   */
  private AnnotatedTypeMirror substituteSubsTypeArgs(
      Map<TypeVariable, AnnotatedTypeMirror> instantiatedMap,
      Map<TypeVariable, AnnotatedTypeMirror> map,
      AnnotatedTypeMirror type) {
    TypeVariableSubstitutor typeVarSubstitutor = typeFactory.getTypeVarSubstitutor();
    AnnotatedTypeMirror result =
        instantiatedMap.isEmpty() ? type : typeVarSubstitutor.substitute(instantiatedMap, type);
    return typeVarSubstitutor.substituteWithoutCopyingTypeArguments(map, result);
  }
}
