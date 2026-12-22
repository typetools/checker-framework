package org.checkerframework.checker.resourceleak;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import org.checkerframework.checker.mustcall.MustCallAnnotatedTypeFactory;
import org.checkerframework.checker.mustcall.MustCallChecker;
import org.checkerframework.checker.mustcall.MustCallNoCreatesMustCallForChecker;
import org.checkerframework.checker.mustcall.qual.CreatesMustCallFor;
import org.checkerframework.checker.mustcall.qual.Owning;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsChecker;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.ObjectCreationNode;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFAbstractValue;
import org.checkerframework.framework.source.SourceChecker;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeSystemError;
import org.checkerframework.javacutil.TypesUtils;

/**
 * Collection of static utility functions related to the various (sub-) checkers within the
 * ResourceLeakChecker.
 */
public final class ResourceLeakUtils {

  /** Do not instantiate; this class is a collection of static methods. */
  private ResourceLeakUtils() {
    throw new Error("Do not instantiate");
  }

  /** List of checker names associated with the Resource Leak Checker. */
  public static List<String> rlcCheckers =
      new ArrayList<>(
          Arrays.asList(
              ResourceLeakChecker.class.getCanonicalName(),
              RLCCalledMethodsChecker.class.getCanonicalName(),
              MustCallChecker.class.getCanonicalName(),
              MustCallNoCreatesMustCallForChecker.class.getCanonicalName()));

  /**
   * Given a type factory that is part of the resource leak checker hierarchy, returns the {@link
   * ResourceLeakChecker} in the checker hierarchy.
   *
   * @param referenceAtf the type factory to retrieve the {@link ResourceLeakChecker} from; must be
   *     part of the Resource Leak hierarchy
   * @return the {@link ResourceLeakChecker} in the checker hierarchy
   */
  public static ResourceLeakChecker getResourceLeakChecker(AnnotatedTypeFactory referenceAtf) {
    return getResourceLeakChecker(referenceAtf.getChecker());
  }

  /**
   * Given a checker that is part of the resource leak checker hierarchy, returns the {@link
   * ResourceLeakChecker} in the checker hierarchy.
   *
   * @param referenceChecker the checker to retrieve the {@link ResourceLeakChecker} from; must be
   *     part of the Resource Leak hierarchy
   * @return the {@link ResourceLeakChecker} in the checker hierarchy
   */
  public static ResourceLeakChecker getResourceLeakChecker(SourceChecker referenceChecker) {
    if (referenceChecker instanceof ResourceLeakChecker rlc) {
      return rlc;
    } else if (referenceChecker instanceof RLCCalledMethodsChecker
        || referenceChecker instanceof MustCallChecker) {
      return getResourceLeakChecker(referenceChecker.getParentChecker());
    } else {
      throw new TypeSystemError(
          "Bad argument to ResourceLeakUtils#getResourceLeakChecker(): "
              + (referenceChecker == null ? "null" : referenceChecker.getClass().getSimpleName()));
    }
  }

  /**
   * Given a type factory that is part of the resource leak checker hierarchy, returns the {@link
   * RLCCalledMethodsChecker} in the checker hierarchy.
   *
   * @param referenceAtf the type factory to retrieve the {@link RLCCalledMethodsChecker} from; must
   *     be part of the Resource Leak hierarchy
   * @return the {@link RLCCalledMethodsChecker} in the checker hierarchy
   */
  public static RLCCalledMethodsChecker getRLCCalledMethodsChecker(
      AnnotatedTypeFactory referenceAtf) {
    return getRLCCalledMethodsChecker(referenceAtf.getChecker());
  }

  /**
   * Given a checker that is part of the resource leak checker hierarchy, returns the {@link
   * RLCCalledMethodsChecker} in the checker hierarchy.
   *
   * @param referenceChecker the checker to retrieve the {@link RLCCalledMethodsChecker} from; must
   *     be part of the Resource Leak hierarchy
   * @return the {@link RLCCalledMethodsChecker} in the checker hierarchy
   */
  public static RLCCalledMethodsChecker getRLCCalledMethodsChecker(SourceChecker referenceChecker) {
    if (referenceChecker instanceof RLCCalledMethodsChecker rlccmc) {
      return rlccmc;
    } else if (referenceChecker instanceof ResourceLeakChecker) {
      return getRLCCalledMethodsChecker(
          referenceChecker.getSubchecker(RLCCalledMethodsChecker.class));
    } else if (referenceChecker instanceof MustCallChecker) {
      return getRLCCalledMethodsChecker(referenceChecker.getParentChecker());
    } else {
      throw new TypeSystemError(
          "Bad argument to"
              + " ResourceLeakUtils#getRLCCalledMethodsChecker(): "
              + (referenceChecker == null ? "null" : referenceChecker.getClass().getSimpleName()));
    }
  }

  /**
   * Returns the result of {@code transferFunction}, after adding to it the information that its
   * input contains about each {@link Owning} field but that {@code transferFunction} discarded.
   *
   * <p>Usually, a constructor call does not invalidate that information, even if the constructor
   * has side effects. The Resource Leak Checker generally permits code to assign a non-final owning
   * field of an object that is not under construction only if the enclosing method is annotated as
   * {@link CreatesMustCallFor}, which cannot be written on a constructor.
   *
   * <p>There are exceptions, for which this method does not add information:
   *
   * <ul>
   *   <li>The receiver of the field access might evaluate to a different object after the
   *       constructor call, as in {@code this.nonFinalField.owningField}.
   *   <li>The object creation creates an anonymous class that has an instance initializer. The
   *       {@code @CreatesMustCallFor} annotation of the enclosing method permits the instance
   *       initializer to assign an owning field.
   *   <li>The receiver of the field access might be an argument that the constructor takes
   *       ownership of. A constructor can assign an owning field of its {@code @Owning} parameter.
   *   <li>The field is static, and the {@code -ApermitStaticOwning} command-line option is
   *       supplied. That option permits any code to assign a static owning field.
   * </ul>
   *
   * <p>This method does not account for the {@code -ApermitInitializationLeak} command-line option,
   * which unsoundly permits a constructor to assign an owning field of another instance of its
   * class.
   *
   * @param <V> the type of abstract values
   * @param <S> the type of stores
   * @param node an object creation
   * @param input the input to the transfer function for {@code node}
   * @param transferFunction a transfer function for object creations
   * @param mcAtf the Must Call Checker's type factory
   * @return the result of {@code transferFunction}, plus information about owning fields
   */
  public static <V extends CFAbstractValue<V>, S extends CFAbstractStore<V, S>>
      TransferResult<V, S> visitObjectCreationRetainingOwningFields(
          ObjectCreationNode node,
          TransferInput<V, S> input,
          BiFunction<ObjectCreationNode, TransferInput<V, S>, TransferResult<V, S>>
              transferFunction,
          MustCallAnnotatedTypeFactory mcAtf) {
    if (TreeUtils.hasInstanceInitializer(node.getTree().getClassBody())) {
      return transferFunction.apply(node, input);
    }

    // The type of each parameter that the constructor takes ownership of.
    List<TypeMirror> owningParameterTypes = new ArrayList<>();
    for (VariableElement param : TreeUtils.getSuperConstructor(node.getTree()).getParameters()) {
      if (mcAtf.getDeclAnnotation(param, Owning.class) != null) {
        owningParameterTypes.add(param.asType());
      }
    }
    boolean permitStaticOwning = mcAtf.getChecker().hasOption("permitStaticOwning");
    Types types = mcAtf.getChecker().getTypeUtils();

    // Compute this before calling `transferFunction`, which might side-effect the input's store.
    Map<FieldAccess, V> owningFieldValues = new HashMap<>();
    input
        .getRegularStore()
        .getFieldValues()
        .forEach((fieldAccess, value) -> {
          JavaExpression receiver = fieldAccess.getReceiver();
          if (!receiver.isAssignableByOtherCode()
              && mcAtf.getDeclAnnotation(fieldAccess.getField(), Owning.class) != null
              && !(permitStaticOwning && fieldAccess.isStatic())
              && owningParameterTypes.stream()
                  .noneMatch(type -> TypesUtils.canAlias(type, receiver.getType(), types))) {
            owningFieldValues.put(fieldAccess, value);
          }
        });

    TransferResult<V, S> result = transferFunction.apply(node, input);
    // The transfer function for an object creation returns a result that contains only one store.
    S store = result.getRegularStore();
    owningFieldValues.forEach((fieldAccess, value) -> {
      // If the store contains a value, it comes from the constructor's postcondition.
      V postconditionValue = store.getValue(fieldAccess);
      store.insertValue(
          fieldAccess,
          postconditionValue == null ? value : value.greatestLowerBound(postconditionValue));
    });
    return result;
  }
}
