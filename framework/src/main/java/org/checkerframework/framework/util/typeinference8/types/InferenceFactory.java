package org.checkerframework.framework.util.typeinference8.types;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.AssignmentTree;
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
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Types;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import java.util.ArrayList;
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
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.interning.qual.Interned;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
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
import org.checkerframework.javacutil.AnnotationMirrorMap;
import org.checkerframework.javacutil.AnnotationUtils;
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
        AnnotatedTypeMirror variableAtm =
            context.useLocalVariableDefault
                ? factory.getAnnotatedTypeLhs(contextTree)
                : assignedToVariable(factory, contextTree);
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
        AnnotatedTypeMirror component = arrayComponentTypeFromContext(newArrayTree);
        if (component == null) {
          component = factory.getAnnotatedType(newArrayTree).getComponentType();
        }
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
      default ->
          throw new BugInCF(
              "Unexpected assignment context.%nKind: %s%nTree: %s",
              contextTree.getKind(), contextTree);
    }
  }

  /**
   * Returns true if the expression for which type arguments are being inferred is the initializer
   * of a local variable whose type is a type variable, and the local-variable default changes the
   * type of the local variable. For example, for {@code U local = m();} in the Nullness Checker,
   * the type of {@code local} is {@code @Nullable U} with the default and {@code U} without it.
   *
   * <p>{@link #getTargetType} does not apply the default, for the reason given at {@link
   * #assignedToVariable}. But {@code local} can hold any value of the type with the default, so if
   * inference fails without the default, then it should be tried again with the default. For
   * example, for {@code <T> T id(T t)} and {@code @Nullable U nble}, inference for {@code U local =
   * id(nble);} succeeds only with the default.
   *
   * @return true if the local-variable default changes the target type
   */
  public boolean localVariableDefaultChangesTargetType() {
    if (!(context.typeFactory instanceof GenericAnnotatedTypeFactory<?, ?, ?, ?> factory)) {
      return false;
    }
    Tree contextTree = TreePathUtil.getContextForPolyExpression(context.getPathToExpression());
    if (!(contextTree instanceof VariableTree)) {
      return false;
    }
    AnnotatedTypeMirror withoutDefault = assignedToVariable(factory, contextTree);
    return withoutDefault.getKind() == TypeKind.TYPEVAR
        && !AnnotationUtils.areSame(
            withoutDefault.getPrimaryAnnotations(),
            factory.getAnnotatedTypeLhs(contextTree).getPrimaryAnnotations());
  }

  /**
   * Returns the component type of {@code newArrayTree}, computed from the context of {@code
   * newArrayTree} and without the types of its initializers. Returns null if the context does not
   * determine the component type.
   *
   * <p>The target type of an array initializer, such as {@code list.toArray(new I[0])} in {@code
   * new I[][] {list.toArray(new I[0])}}, is the component type of the array creation. The type that
   * {@link AnnotatedTypeFactory#getAnnotatedType(Tree)} returns for an array creation depends on
   * the types of its initializers: for example, {@link
   * org.checkerframework.framework.type.treeannotator.PropagationTreeAnnotator} computes the least
   * upper bound of their annotations. So computing the target type of an initializer from that type
   * requires the type of the initializer whose type arguments are being inferred, and inference can
   * return only a partial result for it. The type that the context of the array creation requires
   * does not depend on the initializers.
   *
   * <p>If {@code newArrayTree} has an element type, as in {@code new I[][] {...}}, then this method
   * takes only the primary annotations of the component type from the context. {@code
   * PropagationTreeAnnotator} does the same, so every deeper annotation of the array creation is a
   * default, even if the type that the context requires has a different annotation there. If {@code
   * newArrayTree} has no element type, as in {@code {...}}, then the type-checker checks each
   * initializer against the type that the context requires, so this method returns the component
   * type of that type.
   *
   * <p>This method returns null if {@code newArrayTree} contains an explicit annotation, because
   * the component type of {@code newArrayTree} then might differ from the one that its context
   * requires. It also returns null if the context of {@code newArrayTree} is not an assignment, a
   * variable declaration, a return statement in a method, or an array creation for which this
   * method returns non-null, because the types of other contexts can depend on type argument
   * inference. It also returns null if the Java type that the context requires is not the Java type
   * of {@code newArrayTree}, or if {@code newArrayTree} has dimension expressions rather than
   * initializers, as in {@code new String[id(5)]}.
   *
   * @param newArrayTree an array creation
   * @return the component type of {@code newArrayTree}, or null if the context of {@code
   *     newArrayTree} does not determine it
   */
  private @Nullable AnnotatedTypeMirror arrayComponentTypeFromContext(NewArrayTree newArrayTree) {
    GenericAnnotatedTypeFactory<?, ?, ?, ?> factory =
        (GenericAnnotatedTypeFactory<?, ?, ?, ?>) context.typeFactory;
    if (newArrayTree.getInitializers() == null || hasExplicitAnnotation(newArrayTree)) {
      return null;
    }
    TreePath arrayPath = factory.getPath(newArrayTree);
    if (arrayPath == null) {
      return null;
    }
    Tree arrayContext = TreePathUtil.getContextForPolyExpression(arrayPath);
    if (arrayContext == null) {
      return null;
    }
    AnnotatedTypeMirror contextType;
    switch (arrayContext.getKind()) {
      case ASSIGNMENT -> {
        ExpressionTree variable = ((AssignmentTree) arrayContext).getVariable();
        contextType = factory.getAnnotatedTypeLhs(variable);
      }
      case VARIABLE -> contextType = assignedToVariable(factory, arrayContext);
      case RETURN -> {
        Tree enclosing = TreePathUtil.enclosingMethodOrLambda(arrayPath);
        if (!(enclosing instanceof MethodTree methodTree)) {
          return null;
        }
        contextType = factory.getMethodReturnType(methodTree);
      }
      case NEW_ARRAY -> {
        contextType = arrayComponentTypeFromContext((NewArrayTree) arrayContext);
      }
      default -> {
        return null;
      }
    }
    if (!(contextType instanceof AnnotatedArrayType contextArrayType)
        || !factory
            .getProcessingEnv()
            .getTypeUtils()
            .isSameType(contextType.getUnderlyingType(), TreeUtils.typeOf(newArrayTree))) {
      return null;
    }
    AnnotatedTypeMirror contextComponentType = contextArrayType.getComponentType();
    Tree elementTypeTree = newArrayTree.getType();
    if (elementTypeTree == null) {
      return contextComponentType;
    }
    // `newArrayTree` has initializers, so `getType()` returns its component type. For an array
    // creation that has dimension expressions, `getType()` returns the type within all of them.
    AnnotatedTypeMirror componentType = factory.getAnnotatedTypeFromTypeTree(elementTypeTree);
    componentType.replaceAnnotations(contextComponentType.getPrimaryAnnotations());
    return componentType;
  }

  /**
   * Returns true if {@code newArrayTree} contains an explicit type annotation, outside its
   * initializers, as in {@code new @A String @B [] {s}} or {@code new List<@A String>[] {list}}.
   *
   * @param newArrayTree an array creation
   * @return true if {@code newArrayTree} contains an explicit type annotation, outside its
   *     initializers
   */
  private static boolean hasExplicitAnnotation(NewArrayTree newArrayTree) {
    if (!newArrayTree.getAnnotations().isEmpty()) {
      return true;
    }
    for (List<? extends AnnotationTree> dimAnnotations : newArrayTree.getDimAnnotations()) {
      if (!dimAnnotations.isEmpty()) {
        return true;
      }
    }
    Tree elementType = newArrayTree.getType();
    if (elementType == null) {
      return false;
    }
    Boolean found =
        new TreeScanner<Boolean, Void>() {
          @Override
          public Boolean visitAnnotation(AnnotationTree tree, Void p) {
            return true;
          }

          @Override
          public Boolean reduce(Boolean r1, Boolean r2) {
            return Boolean.TRUE.equals(r1) || Boolean.TRUE.equals(r2);
          }
        }.scan(elementType, null);
    return Boolean.TRUE.equals(found);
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
   * receiver. If the type of the receiver is a type variable, returns the type variable's
   * non-variable upper bound.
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
    TypeMirror type = TypesUtils.upperBound(TreeUtils.typeOf(receiverTree));
    return switch (type.getKind()) {
      // javac represents an intersection type or a union type as a subclass of `Type.ClassType`,
      // which implements `DeclaredType`.
      case DECLARED, INTERSECTION, UNION -> (DeclaredType) type;
      default -> null;
    };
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

    // `Types.lub` ignores the lower bound of a captured type variable.  For example, it returns
    // Object for `U` and the capture of `? super U`, though `U` is a subtype of the capture.
    if (TypesUtils.isCapturedTypeVariable(t2) && types.isSubtype(t1, t2)) {
      return t2;
    }
    if (TypesUtils.isCapturedTypeVariable(t1) && types.isSubtype(t2, t1)) {
      return t1;
    }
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
    Theta map = createThetaForTypeParameters(lambda, typeEle);
    context.maps.put(lambda, map);
    return map;
  }

  /**
   * Creates an inference variable for each type parameter of {@code typeEle}; the bounds of each
   * variable are the declared bounds of its type parameter. Unlike {@link #createThetaForLambda},
   * this method neither reads nor writes {@code context.maps}, so it creates new variables on every
   * call.
   *
   * @param tree the tree for which this method creates the inference variables
   * @param typeEle a generic class or interface
   * @return a mapping of the type parameters of {@code typeEle} to the new inference variables
   */
  public Theta createThetaForTypeParameters(ExpressionTree tree, TypeElement typeEle) {
    AnnotatedDeclaredType classType = typeFactory.getAnnotatedType(typeEle);
    Iterator<AnnotatedTypeMirror> iter = classType.getTypeArguments().iterator();
    Theta map = new Theta();
    for (TypeParameterElement param : typeEle.getTypeParameters()) {
      TypeVariable typeVar = (TypeVariable) param.asType();
      AnnotatedTypeVariable atv = (AnnotatedTypeVariable) iter.next();
      @SuppressWarnings("interning:interned.object.creation") // no equal variable is created
      Variable ai = new @Interned Variable(atv, typeVar, tree, context, map);
      map.put(typeVar, ai);
    }
    for (Variable v : map.values()) {
      v.initialBounds(map);
    }
    return map;
  }

  /**
   * Adds to {@code map} an inference variable for each captured type variable that is a type
   * argument of one of {@code capturedTypes} and that is not already in {@code map}. The bounds of
   * each new variable are the bounds of the captured type variable that it replaces (JLS 18.5.5,
   * step 3).
   *
   * @param deconstructor the deconstructor of a record pattern whose type is being inferred (JLS
   *     18.5.5); the tree for which this method creates the new variables
   * @param capturedTypes the captures of the matched type, or of the parameterized types that bound
   *     it (JLS 18.5.5, step 3)
   * @param map the mapping to add to
   */
  public void addVariablesForCapturedTypeArguments(
      ExpressionTree deconstructor, List<AnnotatedDeclaredType> capturedTypes, Theta map) {
    // This replaces every captured type variable that is a type argument of a captured type,
    // including one that the matched type already mentions.  JLS 18.5.5 step 3 requires this:
    // "This includes type variables produced by the capture conversion in this step, and type
    // variables produced by capture conversion elsewhere."  For example, if an outer record
    // pattern has type Pair<? extends B> and the record class Pair<T> has a component of type
    // Box<T>, then a record pattern nested at that component is matched against Box<CAP#1>, where
    // CAP#1 is the capture of ? extends B.  Resolution instantiates the new variable for CAP#1 with
    // a fresh type variable, and upward projection then removes that fresh type variable, so the
    // type of the nested record pattern is Box<? extends B>.
    //
    // Every variable is added to map before the bounds of any are initialized, because the bound
    // of a captured type variable of one captured type can mention a captured type variable of
    // another.
    List<Variable> newVariables = new ArrayList<>();
    for (AnnotatedDeclaredType capturedType : capturedTypes) {
      for (AnnotatedTypeMirror typeArg : capturedType.getTypeArguments()) {
        if (typeArg.getKind() != TypeKind.TYPEVAR
            || !TypesUtils.isCapturedTypeVariable(typeArg.getUnderlyingType())
            || map.get(typeArg.getUnderlyingType()) != null) {
          continue;
        }
        AnnotatedTypeVariable zi = (AnnotatedTypeVariable) typeArg;
        @SuppressWarnings("interning:interned.object.creation") // no equal variable is created
        Variable betai =
            new @Interned Variable(zi, zi.getUnderlyingType(), deconstructor, context, map);
        map.put(zi.getUnderlyingType(), betai);
        newVariables.add(betai);
      }
    }
    for (Variable betai : newVariables) {
      betai.initialBounds(map);
      AnnotatedTypeMirror lowerBound = betai.typeVariable.getLowerBound();
      if (lowerBound.getKind() != TypeKind.NULL) {
        betai
            .getBounds()
            .addBound(
                null,
                VariableBounds.BoundKind.LOWER,
                InferenceType.create(lowerBound, map, context));
      }
    }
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
   * Each element of {@code properTypes} is brought up to date before it is used (see {@link
   * #upToDate(AbstractType)}), even if {@code properTypes} has only one element.
   *
   * <p>The result might share its {@link AnnotatedTypeMirror} with an element of {@code
   * properTypes}; in particular, it does when {@code properTypes} has one element that is up to
   * date. A caller must not mutate the result's annotated type in place, because an element of
   * {@code properTypes} might be stored in a hash set of bounds, whose hash code would change.
   *
   * @param properTypes types to lub
   * @return the least upper bounds of {@code properTypes}, or null
   */
  public @Nullable ProperType lub(Set<ProperType> properTypes) {
    ProperType lub = null;
    for (AbstractType type : withIgnoredReplacedFromAll(properTypes, false)) {
      // Each element is a proper type, because each element of `properTypes` is.
      ProperType properType = (ProperType) type;
      // `lub(lub, properType)` brings both of its inputs up to date.
      lub = (lub == null) ? upToDate(properType) : lub(lub, properType);
    }
    return lub;
  }

  /**
   * Returns {@code types}, in the same order. If there are three or more of them, then each ignored
   * position (see {@link IgnoredAnnotations}) of each type in the result has the annotations of a
   * corresponding position of another of the types at which annotations are not ignored, if there
   * is one. Otherwise, it has the least upper bound or greatest lower bound of its annotations and
   * those of the corresponding positions of the other types, all of which are ignored. Either way,
   * the position is still an ignored position.
   *
   * <p>A least upper bound or greatest lower bound of several types is computed by combining two
   * types at a time. Combining two types that both ignore the annotations at a position can yield a
   * type in which that position is not ignored (see the TODO in {@link #withOriginOf}). Without
   * this replacement, that position would then have annotations that come only from ignored ones,
   * and they would affect the combination with a third type: they would be combined with its
   * annotations there if those are not ignored, and would replace them if those are ignored. So the
   * result would depend on the order in which the types are combined.
   *
   * <p>For two types, {@link IgnoredAnnotations#replaceIgnoredForLubOrGlb} suffices.
   *
   * <p>A type gets no annotations from another type that cannot be viewed as its class. For
   * example, an {@code ArrayList} gets none from a {@code List}. A position that is a type variable
   * and is ignored in every type keeps its annotations (see {@link
   * IgnoredAnnotations#combineBothIgnored}).
   *
   * @param types the inputs to a least upper bound or greatest lower bound computation
   * @param forGlb true if the caller computes a greatest lower bound, false if it computes a least
   *     upper bound
   * @return {@code types}, with ignored positions replaced if there are three or more types
   */
  private List<AbstractType> withIgnoredReplacedFromAll(
      Collection<? extends AbstractType> types, boolean forGlb) {
    if (types.size() < 3) {
      return new ArrayList<>(types);
    }
    List<AbstractType> inputs = new ArrayList<>(types.size());
    for (AbstractType type : types) {
      inputs.add(upToDate(type));
    }
    QualifierHierarchy qh = typeFactory.getQualifierHierarchy();
    // The inputs, with the annotations at each ignored position replaced by ones that are not
    // ignored, where another input has them.
    List<AbstractType> replacedInputs = new ArrayList<>(inputs.size());
    for (int i = 0; i < inputs.size(); i++) {
      AbstractType input = inputs.get(i);
      if (!(input instanceof ProperType properInput) || properInput.getOrigin() == null) {
        // `input` has no ignored positions.
        replacedInputs.add(input);
        continue;
      }
      ProperType replaced = properInput;
      for (int j = 0; j < inputs.size(); j++) {
        if (i == j) {
          continue;
        }
        // Passing the Java type of `replaced` views the other type as the class of `replaced`, so
        // type1() has the Java type of `replaced`.  Passing false for `forGlb` leaves a position
        // unchanged if it is ignored in both types.
        ReplacedTypes pair =
            IgnoredAnnotations.replaceIgnoredForLubOrGlb(
                replaced, inputs.get(j), replaced.getJavaType(), false, qh, context.modelTypes);
        replaced = replaced.withAnnotatedType(pair.type1(), replaced.ignoreAnnotations);
      }
      replacedInputs.add(replaced);
    }
    // Combine the annotations at the positions that are ignored in several inputs.  This is a
    // separate loop because it must combine only annotations that have already been replaced: at a
    // position that is not ignored in some input, the ignored annotations must have no effect.
    List<AbstractType> result = new ArrayList<>(inputs.size());
    for (int i = 0; i < replacedInputs.size(); i++) {
      AbstractType input = replacedInputs.get(i);
      if (!(input instanceof ProperType properInput) || properInput.getOrigin() == null) {
        result.add(input);
        continue;
      }
      ProperType combined = properInput;
      for (int j = 0; j < replacedInputs.size(); j++) {
        if (i == j) {
          continue;
        }
        AnnotatedTypeMirror atm =
            IgnoredAnnotations.combineBothIgnored(
                combined, replacedInputs.get(j), forGlb, qh, context.modelTypes);
        combined = combined.withAnnotatedType(atm, combined.ignoreAnnotations);
      }
      result.add(combined);
    }
    return result;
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
   * Returns the least upper bound of {@code a} and {@code b}. The result ignores annotations (see
   * {@link AbstractType#ignoreAnnotations}) only if both {@code a} and {@code b} do.
   *
   * <p>As with {@link #lub(Set)}, the result might share its {@link AnnotatedTypeMirror} with
   * {@code a} or {@code b}, so a caller must not mutate the result's annotated type in place.
   *
   * @param a type to lub
   * @param b type to lub
   * @return the least upper bound of {@code a} and {@code b}
   */
  private ProperType lub(ProperType a, ProperType b) {
    // Each input is brought up to date before it is used, so that a result that keeps an input's
    // origin (see #withOriginOfEither) is also up to date; see #upToDate.
    a = upToDate(a);
    b = upToDate(b);
    QualifierHierarchy qh = typeFactory.getQualifierHierarchy();
    TypeMirror lubTM = lub(context.env, a.getJavaType(), b.getJavaType());
    ReplacedTypes combined =
        IgnoredAnnotations.replaceIgnoredForLubOrGlb(a, b, lubTM, false, qh, context.modelTypes);
    AnnotatedTypeMirror aAtm = combined.type1();
    AnnotatedTypeMirror bAtm = combined.type2();
    if (a.ignoreAnnotations != b.ignoreAnnotations) {
      // Make the ignored primary annotations bottom, so that they do not change the lub.
      if (a.ignoreAnnotations) {
        aAtm = aAtm.deepCopy();
        aAtm.replaceAnnotations(qh.getBottomAnnotations());
      } else {
        bAtm = bAtm.deepCopy();
        bAtm.replaceAnnotations(qh.getBottomAnnotations());
      }
    }
    AnnotatedTypeMirror lubATM;
    if (isCapturedSupertype(bAtm, aAtm, lubTM)) {
      lubATM = bAtm;
    } else if (isCapturedSupertype(aAtm, bAtm, lubTM)) {
      lubATM = aAtm;
    } else {
      lubATM = AnnotatedTypes.leastUpperBound(typeFactory, aAtm, bAtm, lubTM);
    }
    boolean ignoreAnnotations = a.ignoreAnnotations && b.ignoreAnnotations;
    ProperType withOrigin = withOriginOfEither(a, b, lubTM, lubATM, ignoreAnnotations);
    return withOrigin != null ? withOrigin : new ProperType(lubATM, context, ignoreAnnotations);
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
   * The same happens when any instantiation that the origin of the preferred input depends on
   * changes, even one that does not contribute to that position: the result is then out of date, so
   * {@link ProperType#applyInstantiations} and the parts of the result (see {@code
   * ProperType#partFromOrigin}) are computed from that origin again, and the position loses the
   * combined annotations, which come from neither input alone. Fixing this requires an origin that
   * combines the ignored positions of several inputs.
   *
   * @param a an input to a least upper bound or greatest lower bound computation
   * @param b the other input to that computation
   * @param javaType the Java type of the result of that computation
   * @param atm the annotated type of the result of that computation
   * @param ignoreAnnotations true if the primary annotations of the result should be ignored
   * @return a copy of {@code a} or of {@code b} whose annotated type is {@code atm}, or null
   */
  private @Nullable ProperType withOriginOfEither(
      AbstractType a,
      AbstractType b,
      TypeMirror javaType,
      AnnotatedTypeMirror atm,
      boolean ignoreAnnotations) {
    ProperType fromA = withOriginOf(a, b, javaType, atm, ignoreAnnotations);
    ProperType fromB = withOriginOf(b, a, javaType, atm, ignoreAnnotations);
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
   * the primary annotations. Unlike the comparison in {@link #withOriginOf}, this compares the
   * annotations at the ignored positions of {@code properType} too.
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
   * Returns true if {@code supertype} is a captured type variable whose Java type is {@code lubTM}
   * and {@code subtype} is a subtype of {@code supertype}. If so, {@code supertype} is the least
   * upper bound of the two types. {@link AnnotatedTypes#leastUpperBound} would return a type with
   * the right bounds, but it drops a primary annotation from a type variable within them, such as
   * from {@code @Nullable U} in the capture of {@code ? super @Nullable U}, and the result would
   * not be a supertype of {@code U}.
   *
   * @param supertype a type that might be a supertype of {@code subtype}
   * @param subtype a type that might be a subtype of {@code supertype}
   * @param lubTM the Java type of the least upper bound of the two types
   * @return true if {@code supertype} is a captured type variable that is the least upper bound of
   *     the two types
   */
  private boolean isCapturedSupertype(
      AnnotatedTypeMirror supertype, AnnotatedTypeMirror subtype, TypeMirror lubTM) {
    return TypesUtils.isCapturedTypeVariable(lubTM)
        && context.types.isSameType((Type) supertype.getUnderlyingType(), (Type) lubTM)
        && typeFactory.getTypeHierarchy().isSubtype(subtype, supertype);
  }

  /**
   * Returns {@code result}, the least upper bound or greatest lower bound of {@code input} and
   * {@code other}, as a proper type with the origin of {@code input} (see {@link
   * ProperType#getOrigin}). Returns null if {@code result} cannot have that origin, which is the
   * usual case, because most types have no origin. It can have that origin if all of these hold:
   *
   * <ul>
   *   <li>{@code input} is a proper type with an origin,
   *   <li>{@code result} has the Java type of {@code input},
   *   <li>{@code result} has the annotations of {@code input}, except possibly its primary
   *       annotations and the annotations at its ignored positions, and
   *   <li>each ignored position of {@code input} is ignored in {@code result} too: no position of
   *       {@code other} whose annotations are not ignored corresponds to it (see {@link
   *       IgnoredAnnotations#ignoredPositionsCorrespondToIgnored}). At such a position, {@code
   *       result} has the annotations of {@code other}; see {@link
   *       IgnoredAnnotations#replaceIgnoredForLubOrGlb}.
   * </ul>
   *
   * @param input an input to a least upper bound or greatest lower bound
   * @param other the other input
   * @param javaType the Java type of {@code result}
   * @param result the annotated type of the least upper bound or greatest lower bound of {@code
   *     input} and {@code other}
   * @param ignoreAnnotations true if the primary annotations of the result should be ignored
   * @return {@code result} as a proper type with the origin of {@code input}, or null
   */
  private @Nullable ProperType withOriginOf(
      AbstractType input,
      AbstractType other,
      TypeMirror javaType,
      AnnotatedTypeMirror result,
      boolean ignoreAnnotations) {
    if (!(input instanceof ProperType properInput)
        || properInput.getOrigin() == null
        || !context.types.isSameType((Type) properInput.getJavaType(), (Type) javaType)) {
      return null;
    }
    QualifierHierarchy qh = typeFactory.getQualifierHierarchy();
    // `input` with the primary annotations of `result`, so that only the other annotations are
    // compared.
    AnnotatedTypeMirror inputWithResultPrimaries = properInput.getAnnotatedType().deepCopy();
    IgnoredAnnotations.copyPrimaryAnnotations(result, inputWithResultPrimaries, qh);
    ReplacedTypes compared =
        IgnoredAnnotations.replaceIgnoredForEquality(
            properInput.withAnnotatedType(inputWithResultPrimaries, false),
            new ProperType(result, context),
            qh);
    // Compare the type arguments of enclosing types too, which the type hierarchy does not.
    // Otherwise, an origin could be kept that, when instantiations are applied again, would replace
    // the annotations of those type arguments of the result by those of `input`.
    if (!context.areMutualSubtypesIncludingEnclosingTypes(compared.type1(), compared.type2())) {
      return null;
    }
    // Keeping the origin at a position that is not ignored in `result` would make later
    // comparisons ignore its annotations, and applying instantiations again would overwrite them.
    // TODO: Keep the origin at the positions that are ignored in `result`, rather than discarding
    // it, when the ignored positions of each input include some that are not ignored positions of
    // the other input.  As it is, a position that is ignored in both inputs then holds the lub or
    // glb of their annotations as annotations that are not ignored.  For example, let `A` ignore
    // the first two type arguments of `Triple<String, String, String>`, and let `B` ignore the
    // first and third.  The glb of `A` and `B` has no origin, and its first type argument is the
    // glb of theirs, so a later comparison of that glb with another type does not ignore its first
    // type argument.  Fixing this requires an origin that combines the ignored positions of several
    // inputs.
    //
    // Suppose that a set of types to lub or glb also contains `C`, whose first type argument is not
    // ignored.  #withIgnoredReplacedFromAll has already given the first type arguments of `A` and
    // `B` the annotations of `C`'s, so losing the origin does not lose the constraint from `C`,
    // whatever the order of the types.  If instead `C`'s first type argument is ignored too, then
    // #withIgnoredReplacedFromAll has given the first type argument of each of the three types the
    // lub or glb of the annotations of all three, so it does not matter that the combination of `A`
    // and `B` replaces the annotations of `C`'s.  The result can still depend on the order if `C`
    // cannot be viewed as the class of `A` or `B`, or if the first type arguments are type
    // variables and all of them are ignored.
    //
    // When a position is an ignored position of `other` too, keeping the origin of `input` alone
    // makes the position depend on the instantiation from `input` only.  #withOriginOfEither
    // chooses the input whose origin gives the right annotations now; see the TODO there.
    // Discarding the origin in that case would be wrong: the ignored positions would become real
    // annotations, and would not be updated when Resolution#resolveIgnoredAnnotations replaces the
    // instantiations that ignore annotations.
    if (!ignoredPositionsCorrespondToIgnoredAtEachBound(properInput, other, javaType)) {
      return null;
    }
    return properInput.withAnnotatedType(result, ignoreAnnotations);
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
  public @Nullable AbstractType glb(Set<? extends AbstractType> abstractTypes) {
    AbstractType glb = null;
    for (AbstractType abstractType : withIgnoredReplacedFromAll(abstractTypes, true)) {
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
    // IgnoredAnnotations#replaceIgnoredForLubOrGlb.
    //
    // TODO: Nothing is replaced if `a` and `b` are of different classes, such as `Child<T>` and
    // `Parent<T>`.  AnnotatedTypes#annotatedGLB then takes all but the primary annotations from the
    // narrower one, so an ignored position of the narrower one keeps its annotations, even where
    // the corresponding position of the other one has annotations that are not ignored, and the
    // result keeps that position ignored (see
    // IgnoredAnnotations#ignoredPositionsCorrespondToIgnored).  For example, the greatest lower
    // bound of `Child<A>` and `Parent<@Nullable String>`, where `Child<T> extends Parent<T>` and
    // the instantiation of A ignores annotations, should have `@Nullable String` as its type
    // argument, but it has the instantiation's.  The ignored positions of the narrower one should
    // get the annotations of the corresponding positions of the other one viewed as the narrower
    // one's supertype.  That requires matching the positions of the two types in their common
    // supertype (`Parent`) and mapping each back to the corresponding position of `Child`, through
    // the type parameters of `Child`.
    ReplacedTypes combined =
        IgnoredAnnotations.replaceIgnoredForLubOrGlb(
            a, b, glb, true, typeFactory.getQualifierHierarchy(), context.modelTypes);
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
    ProperType withOrigin = withOriginOfEither(a, b, glb, glbATM, ignoreAnnotations);
    if (withOrigin != null) {
      return withOrigin;
    }
    ProperType intersectionWithOrigin =
        intersectionWithOrigin(a, b, glb, glbATM, ignoreAnnotations);
    if (intersectionWithOrigin != null) {
      return intersectionWithOrigin;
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
   * Returns a proper type whose annotated type is {@code atm} and whose origin (see {@link
   * ProperType#getOrigin}) is the greatest lower bound of the origin of one of {@code a} and {@code
   * b} and the other one. Returns null unless all of the following hold:
   *
   * <ul>
   *   <li>{@code javaType} is an intersection type,
   *   <li>both {@code a} and {@code b} are proper types,
   *   <li>exactly one of {@code a} and {@code b} has an origin,
   *   <li>the other one mentions none of the type variables of the inference variables of that
   *       origin,
   *   <li>no ignored position of the one that has an origin corresponds to a position of the other
   *       one whose annotations are not ignored (see {@link
   *       IgnoredAnnotations#ignoredPositionsCorrespondToIgnored}, applied to each bound of {@code
   *       javaType}, of {@code a}, and of {@code b}, where a type that is not an intersection type
   *       is its own only bound), and
   *   <li>the bounds of that greatest lower bound correspond one-to-one, in order and by erasure,
   *       to those of {@code atm}.
   * </ul>
   *
   * <p>{@link #withOriginOf} cannot keep the origin of an input when the greatest lower bound is an
   * intersection type, because an intersection type is never the Java type of an input. Without an
   * origin, the result would treat the annotations at the ignored positions of that input as real
   * annotations, and they would not change when Resolution#resolveIgnoredAnnotations replaces the
   * instantiations that ignore annotations. Each bound of the intersection type is one of the
   * inputs or a bound of one, so its positions are those of that input, and the origin of the
   * result records the ignored positions of each bound (see {@link
   * ProperType#getIntersectionBounds}).
   *
   * <p>TODO: If both {@code a} and {@code b} have an origin, then this method returns null, so the
   * result has no origin. An origin that combines the two would need the variables of both.
   *
   * @param a an input to a greatest lower bound computation
   * @param b the other input to that computation
   * @param javaType the Java type of the result of that computation
   * @param atm the annotated type of the result of that computation
   * @param ignoreAnnotations true if the primary annotations of the result should be ignored
   * @return a proper type whose annotated type is {@code atm} and whose origin is the greatest
   *     lower bound of the origin of one input and the other input, or null
   */
  private @Nullable ProperType intersectionWithOrigin(
      AbstractType a,
      AbstractType b,
      TypeMirror javaType,
      AnnotatedTypeMirror atm,
      boolean ignoreAnnotations) {
    if (javaType.getKind() != TypeKind.INTERSECTION || !a.isProper() || !b.isProper()) {
      return null;
    }
    InferenceType aOrigin = a.getOrigin();
    InferenceType bOrigin = b.getOrigin();
    AbstractType inputWithOrigin;
    InferenceType inputOrigin;
    AbstractType other;
    if (aOrigin != null && bOrigin == null) {
      inputWithOrigin = a;
      inputOrigin = aOrigin;
      other = b;
    } else if (aOrigin == null && bOrigin != null) {
      inputWithOrigin = b;
      inputOrigin = bOrigin;
      other = a;
    } else {
      return null;
    }
    // The origin of the result is the greatest lower bound of `inputOrigin` and `other`, with the
    // variables of `inputOrigin`.  The type variables of `inputOrigin` are those of a method's
    // declaration, so in a recursive call `other` can mention them, as uses of the enclosing
    // method's type parameters.  Applying the instantiations to the origin would then rewrite those
    // uses in `other` too.
    if (ContainsInferenceVariable.hasAnyTypeVariable(
        inputOrigin.getMap().getTypeVariables(), other.getJavaType())) {
      return null;
    }
    // As in #withOriginOf: applying instantiations to the origin overwrites the annotations at each
    // ignored position of `inputWithOrigin`.  So the result gets no origin if one of those
    // positions corresponds to a position of `other` whose annotations are not ignored; otherwise,
    // refreshing the result would discard the annotations of `other` there.
    if (!ignoredPositionsCorrespondToIgnoredAtEachBound(inputWithOrigin, other, javaType)) {
      return null;
    }
    AbstractType originGlb = aOrigin != null ? glb(inputOrigin, b) : glb(a, inputOrigin);
    if (!(originGlb instanceof InferenceType origin)
        || originGlb.getTypeKind() != TypeKind.INTERSECTION
        || atm.getKind() != TypeKind.INTERSECTION) {
      return null;
    }
    // The ignored positions of the result are found by pairing the bounds of the origin with those
    // of `atm` by index (see IgnoredAnnotations#collectIgnoredPositions and
    // ProperType#getIntersectionBounds).  The greatest lower bound of the origin can have a
    // different set of bounds, such as when a bound that contains an inference variable is not a
    // subtype of a bound of the other input that it is a subtype of once instantiated.  Then the
    // bounds do not correspond, so the result gets no origin.
    List<AnnotatedTypeMirror> originBounds =
        ((AnnotatedIntersectionType) origin.getAnnotatedType()).getBounds();
    List<AnnotatedTypeMirror> bounds = ((AnnotatedIntersectionType) atm).getBounds();
    if (originBounds.size() != bounds.size()) {
      return null;
    }
    for (int i = 0; i < bounds.size(); i++) {
      if (!context.modelTypes.isSameType(
          context.modelTypes.erasure(originBounds.get(i).getUnderlyingType()),
          context.modelTypes.erasure(bounds.get(i).getUnderlyingType()))) {
        return null;
      }
    }
    return new ProperType(atm, AnnotationMirrorMap.emptyMap(), context, ignoreAnnotations, origin);
  }

  /**
   * Returns true if no ignored position of {@code input} corresponds to a position of {@code other}
   * whose annotations are not ignored (see {@link
   * IgnoredAnnotations#ignoredPositionsCorrespondToIgnored}).
   *
   * <p>If {@code resultType} is not an intersection type, this compares the two types viewed as
   * {@code resultType}. Otherwise, it compares them at each bound of {@code resultType}, of {@code
   * input}, and of {@code other}, where a type that is not an intersection type is its own only
   * bound:
   *
   * <ul>
   *   <li>Comparing at a declared bound views both types as that bound, so the positions of a bound
   *       of {@code input} are compared with the corresponding positions of {@code other} even if
   *       the two types list their bounds in different orders. Comparing the two intersection types
   *       as a whole would pair their bounds by index.
   *   <li>The Java greatest lower bound drops a bound of an input that another bound is a subtype
   *       of, such as {@code Parent<...>} when the other input is {@code Child<...>}, but the
   *       dropped bound still constrains the corresponding positions of the bound that is kept. So
   *       this compares at the bounds of the inputs as well as at those of {@code resultType}.
   *   <li>At a bound that is not a declared type, such as a type variable, the types are compared
   *       as a whole. So if both are intersection types whose bounds do not correspond one-to-one,
   *       in order and by erasure, then this method returns false.
   * </ul>
   *
   * @param input an input to a least upper bound or greatest lower bound computation, whose ignored
   *     positions are tested
   * @param other the other input to that computation
   * @param resultType the Java type of the result of that computation
   * @return true if no ignored position of {@code input} corresponds to a position of {@code other}
   *     whose annotations are not ignored
   */
  private boolean ignoredPositionsCorrespondToIgnoredAtEachBound(
      AbstractType input, AbstractType other, TypeMirror resultType) {
    QualifierHierarchy qh = typeFactory.getQualifierHierarchy();
    if (resultType.getKind() != TypeKind.INTERSECTION) {
      return IgnoredAnnotations.ignoredPositionsCorrespondToIgnored(
          input, other, resultType, qh, context.modelTypes);
    }
    List<TypeMirror> boundsToCompare = new ArrayList<>();
    addIntersectionBounds(resultType, boundsToCompare);
    addIntersectionBounds(input.getJavaType(), boundsToCompare);
    addIntersectionBounds(other.getJavaType(), boundsToCompare);
    TypeMirror inputType = input.getJavaType();
    TypeMirror otherType = IgnoredAnnotations.upperBoundIfTypeVariable(other).getJavaType();
    boolean boundsCorrespond =
        inputType.getKind() != TypeKind.INTERSECTION
            || otherType.getKind() != TypeKind.INTERSECTION
            || boundsCorrespondInOrder((IntersectionType) inputType, (IntersectionType) otherType);
    for (TypeMirror bound : boundsToCompare) {
      if (bound.getKind() != TypeKind.DECLARED && !boundsCorrespond) {
        return false;
      }
      if (!IgnoredAnnotations.ignoredPositionsCorrespondToIgnored(
          input, other, bound, qh, context.modelTypes)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the bounds of {@code type1} and {@code type2} correspond one-to-one, in order
   * and by erasure.
   *
   * @param type1 an intersection type
   * @param type2 an intersection type
   * @return true if the bounds of {@code type1} and {@code type2} correspond one-to-one, in order
   *     and by erasure
   */
  private boolean boundsCorrespondInOrder(IntersectionType type1, IntersectionType type2) {
    List<? extends TypeMirror> bounds1 = type1.getBounds();
    List<? extends TypeMirror> bounds2 = type2.getBounds();
    if (bounds1.size() != bounds2.size()) {
      return false;
    }
    for (int i = 0; i < bounds1.size(); i++) {
      if (!context.modelTypes.isSameType(
          context.modelTypes.erasure(bounds1.get(i)), context.modelTypes.erasure(bounds2.get(i)))) {
        return false;
      }
    }
    return true;
  }

  /**
   * Adds the bounds of {@code type} to {@code result}: if {@code type} is an intersection type, its
   * bounds; otherwise, {@code type} itself.
   *
   * @param type a type
   * @param result the list to which to add the bounds of {@code type}; side-effected by this method
   */
  private static void addIntersectionBounds(TypeMirror type, List<TypeMirror> result) {
    if (type.getKind() == TypeKind.INTERSECTION) {
      result.addAll(((IntersectionType) type).getBounds());
    } else {
      result.add(type);
    }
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
    // TODO: If `upperBound` or `lowerBound` ignores annotations, then the corresponding bound of
    // the result does not record that, so the checker compares the annotations of that bound as
    // real annotations.  This causes a false positive in
    // checker/tests/nullness/CaptureOfIgnoredPosition.java.
    return template.create(typeVariable, false);
  }

  /**
   * Replaces, in the bounds of each fresh type variable in {@code typeArgs}, every use of a
   * variable in {@code variables} by the corresponding fresh type variable in {@code typeArgs}, and
   * every use of a variable in {@code instantiated} by its instantiation. Returns the fresh type
   * variables, as proper types.
   *
   * <p>This method replaces the bounds of each fresh type variable in place, in both its annotated
   * type and its Java type. Each element of the returned list is a new {@link ProperType} that
   * wraps the same annotated type as the corresponding element of {@code typeArgs}, which might be
   * an {@link InferenceType} because its bounds contained uses of variables.
   *
   * <p>This method first replaces each use of a variable in {@code instantiated} by its own copy of
   * the instantiation, with the use's primary annotations, if any, as {@link
   * TypeVariableSubstitutor#substitute} does. Then it replaces each use of a variable in {@code
   * variables} by the fresh type variable itself, not a copy, so that recursive bounds share the
   * fresh type variables. The second replacement also applies within the copies of instantiations
   * that the first replacement inserted.
   *
   * <p>If a bound of a fresh type variable is exactly a use of a variable in {@code variables},
   * then that bound becomes another fresh type variable in {@code typeArgs}. In that case, if the
   * fresh type variable whose bound is set has primary annotations, then setting the bound also
   * replaces the primary annotations of the fresh type variable that becomes the bound.
   *
   * <p>{@code typeArgs} and {@code variables} are parallel lists: {@code typeArgs.get(i)} is the
   * instantiation of {@code variables.get(i)}.
   *
   * @param typeArgs the instantiations of {@code variables}, each of which is a fresh type variable
   *     that {@link #createFreshTypeVariable} created; this method side-effects their bounds
   * @param variables the variables that {@code typeArgs} instantiates
   * @param instantiated variables, not in {@code variables}, each of which has an instantiation
   * @return a new list that contains, for each element of {@code typeArgs}, a new proper type for
   *     the same fresh type variable
   */
  public List<AbstractType> getSubsTypeArgs(
      List<AbstractType> typeArgs, List<Variable> variables, Collection<Variable> instantiated) {
    Map<TypeVariable, AnnotatedTypeMirror> map = new HashMap<>();
    for (int i = 0; i < typeArgs.size(); i++) {
      map.put(variables.get(i).getJavaType(), typeArgs.get(i).getAnnotatedType());
    }
    // Uses of `instantiated` are replaced first, by a substitution that copies and that applies the
    // primary annotations on each use.  Uses of `variables` are then replaced without copying, so
    // that the bound of a fresh type variable can refer to that same type variable.
    // TODO: `instantiatedMap` holds only the annotated type of each instantiation, not its origin
    // (see ProperType#getOrigin).  So a position of an instantiation whose annotations are ignored
    // becomes, in the bound of a fresh type variable, a position whose annotations are not ignored,
    // and the bound does not change if the instantiation later does.  One fix is to make the bound
    // of a fresh type variable record its ignored positions, as the origin of a ProperType does
    // (see the TODO in ProperType#create).  Another fix is to rebuild the bound once the
    // instantiation is final.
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
    TypeVariableSubstitutor typeVarSubstitutor = typeFactory.getTypeVarSubstitutor();
    List<AbstractType> subsTypeArgs = new ArrayList<>();
    for (AbstractType typeArg : typeArgs) {
      AnnotatedTypeVariable capTypeVar = (AnnotatedTypeVariable) typeArg.getAnnotatedType();
      AnnotatedTypeMirror upperBound =
          typeVarSubstitutor.substituteWithoutCopyingTypeArguments(
              map, substituteIfNonEmpty(instantiatedMap, capTypeVar.getUpperBound()));
      AnnotatedTypeMirror lowerBound =
          typeVarSubstitutor.substituteWithoutCopyingTypeArguments(
              map, substituteIfNonEmpty(instantiatedMap, capTypeVar.getLowerBound()));
      // TODO: If a bound is exactly a use of a variable in `variables`, then `upperBound` or
      // `lowerBound` is another fresh type variable in `typeArgs`, and if `capTypeVar` has primary
      // annotations, then the setters below replace the primary annotations of that other fresh
      // type variable (via `fixupBoundAnnotations`).  Installing a copy of the other fresh type
      // variable would prevent that, but a copy that is made before this loop has replaced the
      // bounds of the other fresh type variable would retain the old bounds.
      capTypeVar.setUpperBound(upperBound);
      capTypeVar.setLowerBound(lowerBound);
      // The Java type of the fresh type variable has the bounds that createFreshTypeVariable gave
      // it, which still mention the type variables of `variables`.  Give it the substituted bounds
      // too, because the subtype and assignability checks of ProperType compare Java types.
      TypesUtils.setFreshTypeVariableBounds(
          capTypeVar.getUnderlyingType(),
          upperBound.getUnderlyingType(),
          lowerBound.getUnderlyingType(),
          context.env);
      subsTypeArgs.add(new ProperType(capTypeVar, context));
    }
    return subsTypeArgs;
  }

  /**
   * Returns a copy of {@code type} in which each use of a type variable in {@code map} is replaced
   * by its value in {@code map}, with the primary annotations of the use applied; or {@code type}
   * itself if {@code map} is empty.
   *
   * @param map a map from type variables to their replacements
   * @param type a type
   * @return {@code type} with the type variables in {@code map} replaced, or {@code type} itself
   */
  private AnnotatedTypeMirror substituteIfNonEmpty(
      Map<TypeVariable, AnnotatedTypeMirror> map, AnnotatedTypeMirror type) {
    return map.isEmpty() ? type : typeFactory.getTypeVarSubstitutor().substitute(map, type);
  }
}
