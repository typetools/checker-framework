package org.checkerframework.framework.util.typeinference8;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.Tree;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.interning.qual.InternedDistinct;
import org.checkerframework.checker.modifiability.qual.Growable;
import org.checkerframework.checker.modifiability.qual.Replaceable;
import org.checkerframework.checker.modifiability.qual.Shrinkable;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.util.typeinference8.types.ProperType;
import org.checkerframework.framework.util.typeinference8.types.Variable;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.MapsP;

/** The result of type argument inference. */
public class InferenceResult {

  /** An empty inference result. */
  @SuppressWarnings("interning:assignment")
  private static final @InternedDistinct InferenceResult emptyResult =
      new InferenceResult(Collections.emptyList(), Collections.emptySet(), false, "");

  /**
   * Returns an empty inference result.
   *
   * @return an empty inference result
   */
  public static InferenceResult emptyResult() {
    return emptyResult;
  }

  /**
   * A mapping from a tree that needs type argument inference to a map from type parameter to its
   * inferred annotated type argument. If inference failed, this map will be empty.
   */
  private final Map<Tree, Map<TypeVariable, AnnotatedTypeMirror>> results;

  /**
   * If true, then type argument inference failed because an annotated type could not be inferred.
   */
  private final boolean annoInferenceFailed;

  /**
   * The method invocations, class instance creations, and method references that need unchecked
   * conversion.
   *
   * @see Java8InferenceContext#needUncheckedConversion
   */
  private final Set<? extends ExpressionTree> needUncheckedConversion;

  /** True if inference crashed. */
  private final boolean inferenceCrashed;

  /** If {@code annoInferenceFailed}, then this is the error message to report to the user. */
  private final String errorMsg;

  /**
   * Creates an inference result.
   *
   * @param variables instantiated variables
   * @param needUncheckedConversion the expressions that need unchecked conversion
   * @param annoInferenceFailed true if inference failed because of annotations
   * @param errorMsg message to report to users if inference failed
   */
  public InferenceResult(
      Collection<Variable> variables,
      Set<? extends ExpressionTree> needUncheckedConversion,
      boolean annoInferenceFailed,
      String errorMsg) {
    this(variables, needUncheckedConversion, annoInferenceFailed, false, errorMsg);
  }

  /**
   * Creates an inference result.
   *
   * @param variables instantiated variables
   * @param needUncheckedConversion the expressions that need unchecked conversion
   * @param annoInferenceFailed true if inference failed because of annotations
   * @param inferenceCrashed true if the type argument inference code crashed
   * @param errorMsg message to report to users if inference failed
   */
  public InferenceResult(
      Collection<Variable> variables,
      Set<? extends ExpressionTree> needUncheckedConversion,
      boolean annoInferenceFailed,
      boolean inferenceCrashed,
      String errorMsg) {
    this.results = convert(variables);
    this.needUncheckedConversion = needUncheckedConversion;
    this.annoInferenceFailed = annoInferenceFailed;
    this.errorMsg = errorMsg;
    this.inferenceCrashed = inferenceCrashed;
  }

  /**
   * Creates a copy of the given inference result that holds only the information about the given
   * expression. The copy does not share any mutable state with {@code other}: its maps are new, and
   * its type arguments are deep copies.
   *
   * @param other an inference result
   * @param expressionTree the expression whose information to copy
   */
  private InferenceResult(InferenceResult other, ExpressionTree expressionTree) {
    this.results = new HashMap<>(4);
    Map<TypeVariable, AnnotatedTypeMirror> otherTypeArgs = other.results.get(expressionTree);
    if (otherTypeArgs != null) {
      Map<TypeVariable, AnnotatedTypeMirror> typeArgs =
          new HashMap<>(MapsP.mapCapacity(otherTypeArgs.size()));
      otherTypeArgs.forEach((typeVar, typeArg) -> typeArgs.put(typeVar, typeArg.deepCopy()));
      this.results.put(expressionTree, typeArgs);
    }
    this.needUncheckedConversion =
        other.needsUncheckedConversion(expressionTree)
            ? Collections.singleton(expressionTree)
            : Collections.emptySet();
    this.annoInferenceFailed = other.annoInferenceFailed;
    this.errorMsg = other.errorMsg;
    this.inferenceCrashed = other.inferenceCrashed;
  }

  /**
   * Returns a copy of this inference result that holds only the information about {@code
   * expressionTree}: for {@code expressionTree}, the copy's {@link #getTypeArgumentsForExpression}
   * returns deep copies of the type arguments that this returns, and the copy's {@link
   * #needsUncheckedConversion} returns what this returns. The copy does not share any mutable state
   * with this.
   *
   * @param expressionTree a method invocation, class instance creation, or method reference in this
   *     inference problem
   * @return a copy of this inference result that holds only the information about {@code
   *     expressionTree}
   */
  /* package-private */ InferenceResult copyForExpression(ExpressionTree expressionTree) {
    return new InferenceResult(this, expressionTree);
  }

  /**
   * Returns a mapping from a tree that needs type argument inference to a map from type parameter
   * to its inferred annotated type argument. If inference failed, this map will be empty.
   *
   * @return mapping from a tree that needs type argument inference to a map from type parameter to
   *     its inferred annotated type argument
   */
  public Map<Tree, Map<TypeVariable, AnnotatedTypeMirror>> getResults() {
    return results;
  }

  /**
   * Returns true if {@code expressionTree} needs unchecked conversion. If so, the return type of
   * {@code expressionTree}'s invocation type is erased (JLS 15.12.2.6).
   *
   * @param expressionTree a method invocation, class instance creation, or method reference in this
   *     inference problem
   * @return true if {@code expressionTree} needs unchecked conversion
   */
  public boolean needsUncheckedConversion(ExpressionTree expressionTree) {
    return needUncheckedConversion.contains(expressionTree);
  }

  /**
   * Returns true if type argument inference failed because an annotated type could not be inferred.
   *
   * @return true if type argument inference failed because an annotated type could not be inferred
   */
  public boolean inferenceFailed() {
    return annoInferenceFailed;
  }

  /**
   * Returns true if inference crashed.
   *
   * @return true if inference crashed
   */
  public boolean inferenceCrashed() {
    return inferenceCrashed;
  }

  /**
   * Converts the instantiated variables to a map from expression tree to a map from type variable
   * to its type argument.
   *
   * @param variables instantiated variables
   * @return a map from expression tree to a map from type variable to its type argument
   */
  private static Map<Tree, Map<TypeVariable, AnnotatedTypeMirror>> convert(
      Collection<Variable> variables) {
    Map<Tree, Map<TypeVariable, AnnotatedTypeMirror>> map = new HashMap<>();
    for (Variable variable : variables) {
      @SuppressWarnings("modifiability:assignment") // every value is a new HashMap
      @Growable @Replaceable Map<TypeVariable, AnnotatedTypeMirror> typeMap =
          map.computeIfAbsent(variable.getInvocation(), k -> new HashMap<>());
      ProperType instantiation = variable.getInstantiation();
      assert instantiation != null : "@AssumeAssertion(nullness): variables are instantiated";
      typeMap.put(variable.getJavaType(), instantiation.getAnnotatedType());
    }
    return map;
  }

  /**
   * Returns a mapping from type variable to its type argument for the {@code expressionTree}. If no
   * type arguments were inferred for {@code expressionTree}, then this returns an empty map.
   *
   * @param expressionTree a tree for which type arguments were inferred
   * @return a mapping from type variable to its type argument for the {@code expressionTree}
   */
  public Map<TypeVariable, AnnotatedTypeMirror> getTypeArgumentsForExpression(
      ExpressionTree expressionTree) {
    return results.getOrDefault(expressionTree, Collections.emptyMap());
  }

  /**
   * Returns an error message to report to the user.
   *
   * @return an error message to report to the user
   */
  public String getErrorMsg() {
    return errorMsg;
  }

  /**
   * Switches the {@link TypeVariable}s in {@code results} with the {@code TypeVariable}s in {@code
   * executableType} so that the {@code TypeVariable}s in the result are {@code .equals}. {@link
   * TypesUtils#areSame(TypeVariable, TypeVariable)} is used to decide which type variables to swap.
   *
   * @param executableType annotated method type
   * @param tree method invocation tree
   * @return this
   */
  /* package-private */ InferenceResult swapTypeVariables(
      AnnotatedExecutableType executableType, ExpressionTree tree) {
    @SuppressWarnings("modifiability:assignment") // convert() makes each value a new HashMap
    @Growable @Shrinkable @Replaceable Map<TypeVariable, AnnotatedTypeMirror> map = results.get(tree);
    if (map == null) {
      // No type arguments were inferred for tree, so there is nothing to swap.
      return this;
    }
    for (AnnotatedTypeVariable tv : executableType.getTypeVariables()) {
      TypeVariable typeVariable = tv.getUnderlyingType();
      for (TypeVariable t : new HashSet<>(map.keySet())) {
        if (TypesUtils.areSame(t, typeVariable)) {
          AnnotatedTypeMirror type = map.remove(t);
          assert type != null : "@AssumeAssertion(nullness): t is a key of map";
          map.put(typeVariable, type);
        }
      }
    }
    return this;
  }
}
