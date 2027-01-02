package org.checkerframework.dataflow.util;

import com.sun.source.tree.MethodTree;
import java.util.EnumSet;
import java.util.List;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.BinaryOperation;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.FormalParameter;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.UnaryOperation;
import org.checkerframework.dataflow.expression.ValueLiteral;
import org.checkerframework.dataflow.qual.Deterministic;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;

/**
 * A utility class for working with the {@link SideEffectFree}, {@link Deterministic}, and {@link
 * Pure} annotations.
 *
 * @see SideEffectFree
 * @see Deterministic
 * @see Pure
 */
public final class PurityUtils {

  /** Do not instantiate. */
  private PurityUtils() {
    throw new Error("Do not instantiate PurityUtils.");
  }

  /** Represents a method that is both deterministic and side-effect-free. */
  private static final EnumSet<PurityKind> detAndSeFree =
      EnumSet.of(PurityKind.DETERMINISTIC, PurityKind.SIDE_EFFECT_FREE);

  /**
   * Returns true if the method {@code methodTree} has any purity annotation.
   *
   * @param provider how to get annotations
   * @param methodTree a method to test
   * @return true if the method has any purity annotations
   */
  public static boolean hasPurityAnnotation(AnnotationProvider provider, MethodTree methodTree) {
    return !getPurityKinds(provider, methodTree).isEmpty();
  }

  /**
   * Returns true if the method {@code methodElement} has any purity annotation.
   *
   * @param provider how to get annotations
   * @param methodElement a method to test
   * @return true if the method has any purity annotations
   */
  public static boolean hasPurityAnnotation(
      AnnotationProvider provider, ExecutableElement methodElement) {
    return !getPurityKinds(provider, methodElement).isEmpty();
  }

  /**
   * Returns true if the method {@code methodTree} is deterministic.
   *
   * @param provider how to get annotations
   * @param methodTree a method to test
   * @return true if the method is deterministic
   */
  public static boolean isDeterministic(AnnotationProvider provider, MethodTree methodTree) {
    ExecutableElement methodElement = TreeUtils.elementFromDeclaration(methodTree);
    if (methodElement == null) {
      throw new BugInCF("Could not find element for tree: " + methodTree);
    }
    return isDeterministic(provider, methodElement);
  }

  /**
   * Returns true if the method {@code methodElement} is deterministic.
   *
   * @param provider how to get annotations
   * @param methodElement a method to test
   * @return true if the method is deterministic
   */
  public static boolean isDeterministic(
      AnnotationProvider provider, ExecutableElement methodElement) {
    EnumSet<PurityKind> kinds = getPurityKinds(provider, methodElement);
    return kinds.contains(PurityKind.DETERMINISTIC);
  }

  /**
   * Returns true if the method {@code methodElement} is side-effect-free.
   *
   * <p>This method does not use, and has different semantics than, {@link
   * AnnotationProvider#isSideEffectFree}. This method is concerned only with standard purity
   * annotations.
   *
   * @param provider how to get annotations
   * @param methodElement a method to test
   * @return true if the method is side-effect-free
   */
  public static boolean isSideEffectFree(
      AnnotationProvider provider, ExecutableElement methodElement) {
    EnumSet<PurityKind> kinds = getPurityKinds(provider, methodElement);
    return kinds.contains(PurityKind.SIDE_EFFECT_FREE);
  }

  /**
   * Returns the purity annotations on the method {@code methodTree}.
   *
   * @param provider how to get annotations. Its {@link AnnotationProvider#isSideEffectFree} and
   *     {@link AnnotationProvider#isDeterministic} methods are not used.
   * @param methodTree a method to test
   * @return the types of purity of the method {@code methodTree}; a new set, which the caller can
   *     modify
   */
  public static EnumSet<PurityKind> getPurityKinds(
      AnnotationProvider provider, MethodTree methodTree) {
    ExecutableElement methodElement = TreeUtils.elementFromDeclaration(methodTree);
    if (methodElement == null) {
      throw new BugInCF("Could not find element for tree: " + methodTree);
    }
    return getPurityKinds(provider, methodElement);
  }

  /**
   * Returns the purity annotations on the method {@code methodElement}. {@code @Pure} is treated as
   * an alias for {@code @SideEffectFree} and {@code @Deterministic}.
   *
   * @param provider how to get annotations. Its {@link AnnotationProvider#isSideEffectFree} and
   *     {@link AnnotationProvider#isDeterministic} methods are not used.
   * @param methodElement a method to test
   * @return the types of purity of the method {@code methodElement}; a new set, which the caller
   *     can modify
   */
  public static EnumSet<PurityKind> getPurityKinds(
      AnnotationProvider provider, ExecutableElement methodElement) {
    // Special case for record accessors
    if (ElementUtils.isRecordAccessor(methodElement)
        && ElementUtils.isAutoGeneratedRecordMember(methodElement)) {
      return detAndSeFree.clone();
    }

    AnnotationMirror pureAnnotation = provider.getDeclAnnotation(methodElement, Pure.class);
    if (pureAnnotation != null) {
      return detAndSeFree.clone();
    }

    AnnotationMirror sefAnnotation =
        provider.getDeclAnnotation(methodElement, SideEffectFree.class);
    AnnotationMirror detAnnotation = provider.getDeclAnnotation(methodElement, Deterministic.class);

    EnumSet<PurityKind> result = EnumSet.noneOf(PurityKind.class);
    if (sefAnnotation != null) {
      result.add(PurityKind.SIDE_EFFECT_FREE);
    }
    if (detAnnotation != null) {
      result.add(PurityKind.DETERMINISTIC);
    }
    return result;
  }

  /**
   * Returns true if a side-effect-free call that returns {@code returnType} is also deterministic.
   * That holds when {@code returnType} is void: two calls of a side-effect-free method that returns
   * no value return the same (absent) value.
   *
   * @param returnType the type of the value that a call returns
   * @return true if a side-effect-free call that returns {@code returnType} is deterministic
   */
  public static boolean sideEffectFreeImpliesDeterministic(TypeMirror returnType) {
    return returnType.getKind() == TypeKind.VOID;
  }

  /**
   * Adds {@link PurityKind#DETERMINISTIC} to {@code kinds} if {@code kinds} contains {@link
   * PurityKind#SIDE_EFFECT_FREE} and {@code returnType} is void; see {@link
   * #sideEffectFreeImpliesDeterministic}.
   *
   * <p>{@link #getPurityKinds} and {@link #isDeterministic} do not apply this rule, for two
   * reasons. First, a constructor's return type is void, but a {@code new} expression is not
   * deterministic. Second, a caller might combine purity from several sources, such as the
   * command-line assumptions, and this rule must be applied after all of them.
   *
   * @param kinds the purity of a call; modified by this method
   * @param returnType the type of the value that the call returns
   */
  public static void addDeterminismOfVoidCall(EnumSet<PurityKind> kinds, TypeMirror returnType) {
    if (kinds.contains(PurityKind.SIDE_EFFECT_FREE)
        && sideEffectFreeImpliesDeterministic(returnType)) {
      kinds.add(PurityKind.DETERMINISTIC);
    }
  }

  /**
   * Returns true if the given expression is pure: evaluating it has no side effect, and, in an
   * unchanged environment, every evaluation yields the same location or value.
   *
   * <p>In one way, this method is more conservative than {@code isDeterministic}: it returns false
   * for an expression such as {@code a + b}, which is pure but denotes no location that a method
   * could modify. An operation can appear within the expression, as in {@code a[i + 1]} or {@code
   * get(i + 1)}, if the operation is pure according to {@link #isPureSubexpression}.
   *
   * @param provider how to get annotations
   * @param expression an expression
   * @return true if the given expression is pure
   */
  public static boolean isPure(AnnotationProvider provider, JavaExpression expression) {
    if (expression instanceof BinaryOperation || expression instanceof UnaryOperation) {
      return false;
    }
    return isPureSubexpression(provider, expression);
  }

  /**
   * Returns true if {@code expression} is pure, where {@code expression} is a part of a larger
   * expression, such as an array index or a method argument. Unlike {@link #isPure}, this method
   * returns true for a unary or binary operation, such as {@code i + 1}, whose operands are pure,
   * whose result is primitive, and that is not an increment or decrement. A non-primitive
   * operation, such as the string concatenation {@code s + t}, creates a new object at each
   * evaluation, so this method returns false for it. For the same reason, this method returns false
   * for a method call that boxes a primitive argument, such as {@code identity(i + 1)} where the
   * formal parameter of {@code identity} has type {@code Object}.
   *
   * @param provider how to get annotations
   * @param expression an expression
   * @return true if {@code expression} is pure
   */
  private static boolean isPureSubexpression(
      AnnotationProvider provider, JavaExpression expression) {
    if (expression instanceof LocalVariable
        || expression instanceof FormalParameter
        || expression instanceof ThisReference
        || expression instanceof SuperReference
        || expression instanceof ClassName
        || expression instanceof ValueLiteral) {
      return true;
    } else if (expression instanceof FieldAccess fieldAccess) {
      return isPureSubexpression(provider, fieldAccess.getReceiver());
    } else if (expression instanceof ArrayAccess arrayAccess) {
      return isPureSubexpression(provider, arrayAccess.getArray())
          && isPureSubexpression(provider, arrayAccess.getIndex());
    } else if (expression instanceof MethodCall methodCall) {
      // The call is pure only if the method is effectively `@Pure`.
      EnumSet<PurityKind> purityKinds = getPurityKinds(provider, methodCall.getElement());
      if (!purityKinds.contains(PurityKind.DETERMINISTIC)
          || !purityKinds.contains(PurityKind.SIDE_EFFECT_FREE)) {
        return false;
      }
      // For a static method, the receiver is a ClassName, which is pure.
      if (!isPureSubexpression(provider, methodCall.getReceiver())) {
        return false;
      }
      ExecutableElement method = methodCall.getElement();
      List<? extends VariableElement> parameters = method.getParameters();
      List<JavaExpression> arguments = methodCall.getArguments();
      for (int i = 0; i < arguments.size(); i++) {
        JavaExpression argument = arguments.get(i);
        if (!isPureSubexpression(provider, argument)) {
          return false;
        }
        // Boxing a primitive argument, as when passing `i + 1` to a parameter of type Object,
        // can create a new object at each evaluation.
        if (argument.getType().getKind().isPrimitive()
            && !parameterType(method, parameters, i).getKind().isPrimitive()) {
          return false;
        }
      }
      return true;
    } else if (expression instanceof BinaryOperation binary) {
      return binary.getType().getKind().isPrimitive()
          && isPureSubexpression(provider, binary.getLeft())
          && isPureSubexpression(provider, binary.getRight());
    } else if (expression instanceof UnaryOperation unary) {
      return switch (unary.getOperationKind()) {
        case POSTFIX_DECREMENT, POSTFIX_INCREMENT, PREFIX_DECREMENT, PREFIX_INCREMENT -> false;
        default ->
            unary.getType().getKind().isPrimitive()
                && isPureSubexpression(provider, unary.getOperand());
      };
    } else {
      return false;
    }
  }

  /**
   * Returns the type of the parameter of {@code method} that receives argument {@code i}. For a
   * varargs method, an argument at or after the last parameter is given the varargs component type,
   * because only a primitive argument is of interest and a primitive cannot be the array.
   *
   * @param method a method
   * @param parameters the parameters of {@code method}
   * @param i the index of an argument
   * @return the type of the parameter that receives argument {@code i}
   */
  private static TypeMirror parameterType(
      ExecutableElement method, List<? extends VariableElement> parameters, int i) {
    int last = parameters.size() - 1;
    if (method.isVarArgs() && i >= last) {
      TypeMirror varargsType = parameters.get(last).asType();
      if (varargsType instanceof ArrayType arrayType) {
        return arrayType.getComponentType();
      }
      return varargsType;
    }
    return parameters.get(i).asType();
  }
}
