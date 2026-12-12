package org.checkerframework.framework.util.typeinference8;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.Tree.Kind;
import com.sun.source.util.TreePath;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Types;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.interning.qual.EqualsMethod;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.EqualityAtmComparer;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.util.typeinference8.types.ContainsInferenceVariable;
import org.checkerframework.framework.util.typeinference8.types.Variable;
import org.checkerframework.framework.util.typeinference8.util.Theta;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.MapsP;

/** Implementation of type argument inference. */
public class DefaultTypeArgumentInference implements TypeArgumentInference {

  /** Stack of all inference problems currently being solved. */
  private final ArrayDeque<InvocationTypeInference> java8InferenceStack = new ArrayDeque<>();

  /**
   * A cache from an inference problem to the result of solving it. Its keys hold trees of the
   * compilation unit that the type factory is processing; see {@link #clearCache}. See {@link
   * #canUseCache}.
   *
   * <p>A result can depend on the types of implicitly typed lambda parameters, which are not part
   * of its key. The type factory clears this cache whenever it records a changed type for such a
   * parameter; see {@link AnnotatedTypeFactory#recordLambdaParameterType}.
   */
  private final Map<CacheKey, CacheEntry> inferenceCache;

  /**
   * A key in {@link #inferenceCache}: an inference problem.
   *
   * <p>The same outermost tree can be inferred with different types for the outer method: a caller
   * that infers the type arguments of the outermost tree itself supplies the method type, which may
   * have its polymorphic qualifiers resolved, but a request for a nested tree uses the type from
   * {@link AnnotatedTypeFactory#methodFromUseWithoutTypeArgInference(MethodInvocationTree)}, whose
   * polymorphic qualifiers are not resolved. So, the key includes the outer method type, and a
   * cached result is reused only for an outer method type that is the same as the one it was
   * computed from.
   *
   * <p>Outer method types are compared with {@link SameTypeAtmComparer} rather than with {@link
   * AnnotatedTypeMirror#equals}, which compares underlying types by reference. Each request
   * recomputes the outer method type, and substituting a receiver's type arguments into it (as for
   * a method of a generic class) creates new javac types every time.
   */
  private static final class CacheKey {
    /**
     * The outermost tree of an inference problem (a method invocation or class instance creation).
     */
    private final ExpressionTree outerTree;

    /**
     * The type of the outer method that the inference problem is solved for. It must not be changed
     * while the key is in {@link #inferenceCache}.
     */
    private final AnnotatedExecutableType outerMethodType;

    /** The comparer for outer method types. */
    private final SameTypeAtmComparer comparer;

    /**
     * Creates a CacheKey.
     *
     * @param outerTree the outermost tree of an inference problem (a method invocation or class
     *     instance creation)
     * @param outerMethodType the type of the outer method that the inference problem is solved for.
     *     It must not be changed while the key is in {@link #inferenceCache}.
     * @param comparer the comparer for outer method types
     */
    CacheKey(
        ExpressionTree outerTree,
        AnnotatedExecutableType outerMethodType,
        SameTypeAtmComparer comparer) {
      this.outerTree = outerTree;
      this.outerMethodType = outerMethodType;
      this.comparer = comparer;
    }

    @SuppressWarnings("interning:not.interned") // Checking for exact object.
    @Override
    public boolean equals(@Nullable Object o) {
      if (this == o) {
        return true;
      }
      return o instanceof CacheKey other
          && outerTree == other.outerTree
          && comparer.visit(outerMethodType, other.outerMethodType, null);
    }

    @Override
    public int hashCode() {
      // The outer method type is not hashed, because hashing it consistently with `comparer` would
      // require traversing it.  There are rarely multiple keys with the same outer tree.
      return System.identityHashCode(outerTree);
    }
  }

  /**
   * Compares annotated types like {@link AnnotatedTypeMirror#equals}, except that underlying types
   * are compared with javac's {@link Types#isSameType} rather than by reference, and that type
   * variables other than captured type variables are compared with {@link
   * TypesUtils#areSame(TypeVariable, TypeVariable)}. (Substitution can create a new copy of a
   * method's type variable. The bounds of type variables are compared separately, as component
   * types.) Primary annotations are compared on every component type, so annotated types that
   * differ in any qualifier are not the same.
   */
  private static final class SameTypeAtmComparer extends EqualityAtmComparer {
    /** The javac type utilities. */
    private final Types types;

    /**
     * Creates a SameTypeAtmComparer.
     *
     * @param env the processing environment
     */
    SameTypeAtmComparer(ProcessingEnvironment env) {
      this.types = Types.instance(((JavacProcessingEnvironment) env).getContext());
    }

    @Override
    @EqualsMethod // to make Interning Checker permit the == comparison
    protected boolean compare(AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
      if (type1 == type2) {
        return true;
      }
      if (type1 == null || type2 == null) {
        return false;
      }
      TypeMirror underlying1 = type1.getUnderlyingType();
      TypeMirror underlying2 = type2.getUnderlyingType();
      boolean sameUnderlyingType;
      if (underlying1 instanceof TypeVariable typeVar1
          && underlying2 instanceof TypeVariable typeVar2
          && !TypesUtils.isCapturedTypeVariable(typeVar1)
          && !TypesUtils.isCapturedTypeVariable(typeVar2)) {
        sameUnderlyingType = TypesUtils.areSame(typeVar1, typeVar2);
      } else {
        sameUnderlyingType = types.isSameType((Type) underlying1, (Type) underlying2);
      }
      return sameUnderlyingType && arePrimaryAnnosEqual(type1, type2);
    }

    /**
     * Compares the type arguments and also the enclosing types of two declared types. The
     * superclass does not compare enclosing types, whose primary annotations can differ.
     */
    @Override
    @SuppressWarnings({
      "nullness:return", // like the superclass, returns null for a pair whose visit is in progress
      "nullness:argument" // scan() accepts a null type, such as an absent enclosing type
    })
    public Boolean visitDeclared_Declared(
        AnnotatedDeclaredType type1, AnnotatedDeclaredType type2, Void v) {
      if (visited.contains(type1, type2)) {
        return visited.getResult(type1, type2);
      }
      Boolean r = super.visitDeclared_Declared(type1, type2, v);
      // scan() treats two absent enclosing types as equal.
      return scanAndReduce(type1.getEnclosingType(), type2.getEnclosingType(), v, r);
    }
  }

  /** The comparer for outer method types in {@link #inferenceCache}; created on first use. */
  private @MonotonicNonNull SameTypeAtmComparer sameTypeComparer = null;

  /**
   * A value in {@link #inferenceCache}: the result of solving an inference problem.
   *
   * @param result the result of solving the inference problem, before {@link
   *     InferenceResult#swapTypeVariables} is applied
   * @param lambdaParameterTypes the types that solving the inference problem recorded on the type
   *     factory for implicitly typed lambda parameters. A cache hit records them again, because
   *     solving another inference problem with the same outermost tree can have replaced them.
   */
  private record CacheEntry(
      InferenceResult result, Map<VariableElement, AnnotatedTypeMirror> lambdaParameterTypes) {}

  /**
   * Creates a DefaultTypeArgumentInference whose cache has the default size, {@link
   * AnnotatedTypeFactory#DEFAULT_CACHE_SIZE}.
   */
  public DefaultTypeArgumentInference() {
    this(AnnotatedTypeFactory.DEFAULT_CACHE_SIZE);
  }

  /**
   * Creates a DefaultTypeArgumentInference.
   *
   * @param cacheSize a limit on the number of inference results that this caches
   */
  public DefaultTypeArgumentInference(int cacheSize) {
    inferenceCache = MapsP.createLruCache(cacheSize);
  }

  @SuppressWarnings("interning:not.interned")
  @Override
  public InferenceResult inferTypeArgs(
      AnnotatedTypeFactory typeFactory,
      ExpressionTree expressionTree,
      AnnotatedExecutableType executableType) {
    TreePath pathToExpression = typeFactory.getPath(expressionTree);
    assert pathToExpression != null : "@AssumeAssertion(nullness): the tree is being type-checked";

    // In order to find the type arguments for expressionTree, type arguments for outer method
    // calls may need be inferred, too.
    // So, first find the outermost tree that is required to infer the type arguments for
    // expressionTree
    ExpressionTree outerTree =
        outerInference(
            expressionTree, pathToExpression.getParentPath(), typeFactory.getProcessingEnv());

    for (InvocationTypeInference i : java8InferenceStack) {
      if (i.getInferenceExpression() == outerTree) {
        // Inference is running and is asking for the type of the method before type
        // arguments are substituted. So don't infer any type arguments.  This happens when
        // getting the type of a lambda's returned expression.
        List<Variable> instantiated = new ArrayList<>();
        Theta m = i.context.maps.get(expressionTree);
        if (m == null) {
          return InferenceResult.emptyResult();
        }
        m.values()
            .forEach(var -> {
              if (var.getInstantiation() != null) {
                instantiated.add(var);
              }
            });
        if (instantiated.isEmpty()) {
          return InferenceResult.emptyResult();
        }
        // Like the instantiations, the set of expressions that need unchecked conversion is
        // partial: reducing constraints that have not been reduced yet may add to it.  But some
        // inference variable of `expressionTree` has been instantiated, so its applicability bound
        // set B2 has already been computed, and this set does reflect any unchecked conversion
        // that is necessary for `expressionTree` to be applicable.
        return new InferenceResult(
            instantiated, new LinkedHashSet<>(i.context.needUncheckedConversion), false, "");
      }
    }
    if (outerTree != expressionTree) {
      pathToExpression = typeFactory.getPath(outerTree);
    }
    assert pathToExpression != null : "@AssumeAssertion(nullness): the tree is being type-checked";

    // Null if outerTree is a member reference.
    AnnotatedExecutableType outerMethodType;
    if (outerTree == expressionTree) {
      outerMethodType = executableType;
    } else if (outerTree instanceof MethodInvocationTree mit) {
      outerMethodType = typeFactory.methodFromUseWithoutTypeArgInference(mit).executableType();
    } else if (outerTree instanceof NewClassTree nct) {
      outerMethodType = typeFactory.constructorFromUseWithoutTypeArgInference(nct).executableType();
    } else if (outerTree instanceof MemberReferenceTree) {
      outerMethodType = null;
    } else {
      throw new BugInCF(
          "Unexpected kind of outer expression to infer type arguments: %s", outerTree.getKind());
    }

    boolean useCache = false;
    if (outerMethodType != null && canUseCache(typeFactory, pathToExpression)) {
      useCache = true;
      if (sameTypeComparer == null) {
        sameTypeComparer = new SameTypeAtmComparer(typeFactory.getProcessingEnv());
      }
      CacheEntry cached =
          inferenceCache.get(new CacheKey(outerTree, outerMethodType, sameTypeComparer));
      // A member reference that the cached result has no type arguments for needs another
      // inference, below, that reuses the inference problem.  Do not use the cache for it.
      if (cached != null
          && (cached.result().getResults().containsKey(expressionTree)
              || !(expressionTree instanceof MemberReferenceTree))) {
        cached.lambdaParameterTypes().forEach(typeFactory::recordLambdaParameterType);
        return cached
            .result()
            .copyForExpression(expressionTree)
            .swapTypeVariables(executableType, expressionTree);
      }
    }

    boolean pushedToInferenceStack = false;
    try {
      InvocationTypeInference java8Inference =
          new InvocationTypeInference(typeFactory, pathToExpression);
      java8InferenceStack.push(java8Inference);
      pushedToInferenceStack = true;
      if (outerTree instanceof MemberReferenceTree outerMemberRef) {
        return java8Inference.infer(outerMemberRef);
      } else {
        assert outerMethodType != null
            : "@AssumeAssertion(nullness): outerTree is not a member reference";
        // Copy the outer method type before inference, so that the cache key is not affected by any
        // later change to it.
        AnnotatedExecutableType outerMethodTypeCopy = useCache ? outerMethodType.deepCopy() : null;
        InferenceResult result = java8Inference.infer(outerTree, outerMethodType);
        if (!result.getResults().containsKey(expressionTree)
            && expressionTree instanceof MemberReferenceTree mrt) {
          // The inference of the outer tree did not create any inference variables for the
          // MemberReferenceTree,
          // so its type arguments still need to be inferred. Reuse the same inference problem
          // because the target type of the MemberReferenceTree
          // was already inferred.
          //
          // This can happen in two cases:
          //
          //  1. By the time the constraint formula for expressionTree was reduced, its target
          //     type had become a proper type, so JLS 18.2.1's rule for
          //     <MethodReference -> T> (which requires that T contain an inference variable)
          //     did not apply.  This happens when the target type's function type has a
          //     parameter type that contains one of the outer tree's inference variables: JLS
          //     18.5.2.2 makes such a variable an input variable of the constraint, so it is
          //     resolved and substituted into the constraint before the constraint is reduced.
          //
          //  2. The target type's function type has result void, in which case JLS 18.2.1 says
          //     that <MethodReference -> T> reduces to true.

          TreePath pathToMemberRef = typeFactory.getPath(expressionTree);
          assert pathToMemberRef != null
              : "@AssumeAssertion(nullness): the tree is being type-checked";
          // The result is not cached, because this inference can change the types in it.
          java8Inference.context.setPathToExpression(pathToMemberRef);
          return java8Inference.infer(mrt);
        }
        if (useCache) {
          assert outerMethodTypeCopy != null && sameTypeComparer != null
              : "@AssumeAssertion(nullness): useCache is true";
          inferenceCache.put(
              new CacheKey(outerTree, outerMethodTypeCopy, sameTypeComparer),
              new CacheEntry(result, java8Inference.getRecordedLambdaParameterTypes()));
          // Do not let swapTypeVariables or the caller modify the cached result.
          result = result.copyForExpression(expressionTree);
        }
        return result.swapTypeVariables(executableType, expressionTree);
      }
    } catch (Exception ex) {
      if (typeFactory
          .getChecker()
          .getBooleanOption("convertTypeArgInferenceCrashToWarning", true)) {
        // This should never happen, if javac infers type arguments so should the Checker
        // Framework. However, given how buggy javac inference is, this probably will, so
        // deal with it gracefully.
        return new InferenceResult(
            Collections.emptyList(),
            Collections.emptySet(),
            true,
            true,
            "An exception occurred: " + ex.getLocalizedMessage());
      }
      throw BugInCF.addLocation(outerTree, ex);
    } finally {
      if (pushedToInferenceStack) {
        java8InferenceStack.pop();
      }
    }
  }

  /**
   * Returns true if {@link #inferenceCache} can be used for the inference problem whose outermost
   * tree is the leaf of {@code pathToOuterTree}: the result of that problem does not change if it
   * is solved again later. That is the case if dataflow analysis has finished for the enclosing
   * class (because then the types of the expressions in the problem do not change) and if no other
   * inference problem is being solved (because a problem that is being solved can provide the types
   * of lambda parameters).
   *
   * @param typeFactory a type factory
   * @param pathToOuterTree the path to the outermost tree of an inference problem
   * @return true if {@link #inferenceCache} can be used for the inference problem
   */
  private boolean canUseCache(AnnotatedTypeFactory typeFactory, TreePath pathToOuterTree) {
    if (!typeFactory.shouldCache
        || !java8InferenceStack.isEmpty()
        || !(typeFactory instanceof GenericAnnotatedTypeFactory<?, ?, ?, ?> gatf)) {
      return false;
    }
    ClassTree enclosingClass = TreePathUtil.enclosingClass(pathToOuterTree);
    return enclosingClass != null && gatf.isFlowAnalysisFinished(enclosingClass);
  }

  @Override
  public void clearCache() {
    inferenceCache.clear();
  }

  @Override
  public @Nullable AnnotatedTypeMirror getLambdaParameterType(VariableElement param) {
    // Iteration order of an ArrayDeque used as a stack is innermost inference problem first.
    for (InvocationTypeInference inference : java8InferenceStack) {
      AnnotatedTypeMirror result = inference.getLambdaParameterType(param);
      if (result != null) {
        return result;
      }
    }
    return null;
  }

  /**
   * Returns the outermost tree required to find the type of {@code tree}.
   *
   * @param tree tree that might need an outer tree to find the type
   * @param parentPath path to the parent of {@code tree}, or null if no such parent exists
   * @param env the processing environment
   * @return the outermost tree required to find the type of {@code tree}
   */
  @SuppressWarnings("interning:not.interned") // Checking for exact object.
  public static ExpressionTree outerInference(
      ExpressionTree tree, @Nullable TreePath parentPath, ProcessingEnvironment env) {
    if (parentPath == null) {
      return tree;
    }
    if (!TreeUtils.isPolyExpression(tree)) {
      return tree;
    }

    Tree parentTree = parentPath.getLeaf();
    switch (parentTree.getKind()) {
      case PARENTHESIZED:
      case CONDITIONAL_EXPRESSION:
        ExpressionTree outer =
            outerInference((ExpressionTree) parentTree, parentPath.getParentPath(), env);
        if (outer == parentTree) {
          return tree;
        }
        return outer;
      case METHOD_INVOCATION:
        MethodInvocationTree methodInvocationTree = (MethodInvocationTree) parentTree;
        if (!methodInvocationTree.getTypeArguments().isEmpty()) {
          return tree;
        }
        ExecutableElement methodElement = TreeUtils.elementFromUse(methodInvocationTree);
        if (methodElement.getTypeParameters().isEmpty()) {
          return tree;
        }

        if (TreeUtils.isRawCall(methodInvocationTree, parentPath, env)) {
          return tree;
        }

        if (argumentNeedsInference(
            methodElement, methodInvocationTree.getArguments(), tree, null)) {
          return outerInference((ExpressionTree) parentTree, parentPath.getParentPath(), env);
        }
        return tree;
      case NEW_CLASS:
        NewClassTree newClassTree = (NewClassTree) parentTree;
        if (!newClassTree.getTypeArguments().isEmpty()) {
          return tree;
        }
        ExecutableElement constructor = TreeUtils.elementFromUse(newClassTree);
        // A diamond is never a raw call.  JLS 4.8 says "It is a compile-time error to pass type
        // arguments to a non-static member class or interface of a raw type", and javac rejects a
        // diamond on such a class too, so a diamond invocation that compiles never has an erased
        // constructor type.  The only way `typeOf(newClassTree)` is raw for a diamond is JLS
        // 18.5.2's erasure of the *return* type when unchecked conversion was necessary.  That
        // erasure leaves the constructor's parameter types parameterized, so the type arguments
        // still need to be inferred.
        if (!TreeUtils.isDiamondTree(newClassTree)
            && TypesUtils.isRawCall(TreeUtils.typeOf(newClassTree), constructor, env)) {
          return tree;
        }
        if (argumentNeedsInference(constructor, newClassTree.getArguments(), tree, newClassTree)) {
          return outerInference((ExpressionTree) parentTree, parentPath.getParentPath(), env);
        }
        return tree;
      case RETURN:
        TreePath parentParentPath = parentPath.getParentPath();
        if (parentParentPath.getLeaf() instanceof LambdaExpressionTree) {
          return outerInference(
              (ExpressionTree) parentParentPath.getLeaf(), parentParentPath.getParentPath(), env);
        }
        return tree;
      case CASE:
      case YIELD:
        TreePath switchExpressionPath =
            TreePathUtil.pathTillOfKind(parentPath, Kind.SWITCH_EXPRESSION);
        if (switchExpressionPath == null) {
          // The case or yield is in a switch statement rather than a switch expression, so
          // there is no outer inference.
          return tree;
        }
        parentPath = switchExpressionPath;
        parentTree = parentPath.getLeaf();
      // parentTree is a switch expression, so fall through
      case SWITCH_EXPRESSION:
        ExpressionTree outerTree =
            outerInference((ExpressionTree) parentTree, parentPath.getParentPath(), env);
        if (outerTree == parentTree) {
          return tree;
        }
        return outerTree;

      default:
        return tree;
    }
  }

  /**
   * Returns true if {@code argTree} is pseudo-assigned to a parameter in {@code executableElement}
   * that contains a type variable that needs to be inferred.
   *
   * @param executableElement symbol of method or constructor
   * @param argTrees all the arguments of the method or constructor call
   * @param argTree the argument of interest
   * @param newClassTree the new class tree, or {@code null} if {@code executableElement} is a
   *     method
   * @return true if {@code argTree} is pseudo-assigned to a parameter in {@code executableElement}
   *     that contains a type variable that needs to be inferred
   */
  private static boolean argumentNeedsInference(
      ExecutableElement executableElement,
      List<? extends ExpressionTree> argTrees,
      Tree argTree,
      @Nullable NewClassTree newClassTree) {
    int index = -1;
    for (int i = 0; i < argTrees.size(); i++) {
      @SuppressWarnings("interning") // looking for exact argTree.
      boolean found = argTrees.get(i) == argTree;
      if (found) {
        index = i;
        break;
      }
    }
    if (index == -1) {
      // This happens for an invocation of an inner constructor:
      // var x = new Issue6839<>(1). new Inner<>(1);
      return false;
    }

    ExecutableType executableType = (ExecutableType) executableElement.asType();
    List<? extends TypeMirror> paramTypes = executableType.getParameterTypes();
    if (newClassTree != null) {
      paramTypes = TreeUtils.parametersForArguments(executableElement, newClassTree, paramTypes);
    }
    // There are fewer parameters than arguments if this is a varargs method.
    if (paramTypes.size() <= index) {
      index = paramTypes.size() - 1;
    }
    TypeMirror param = paramTypes.get(index);

    if (executableElement.getKind() == ElementKind.CONSTRUCTOR) {
      List<TypeVariable> list = new ArrayList<>(executableType.getTypeVariables());
      if (newClassTree != null && TreeUtils.isDiamondTree(newClassTree)) {
        DeclaredType declaredType =
            (DeclaredType) ((DeclaredType) TreeUtils.typeOf(newClassTree)).asElement().asType();
        for (TypeMirror typeVar : declaredType.getTypeArguments()) {
          list.add((TypeVariable) typeVar);
        }
      }
      return ContainsInferenceVariable.hasAnyTypeVariable(list, param);
    }
    return ContainsInferenceVariable.hasAnyTypeVariable(executableType.getTypeVariables(), param);
  }
}
