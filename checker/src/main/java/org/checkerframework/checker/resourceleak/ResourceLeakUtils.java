package org.checkerframework.checker.resourceleak;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreeScanner;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import org.checkerframework.checker.collectionownership.CollectionOwnershipAnnotatedTypeFactory;
import org.checkerframework.checker.collectionownership.CollectionOwnershipChecker;
import org.checkerframework.checker.mustcall.MustCallAnnotatedTypeFactory;
import org.checkerframework.checker.mustcall.MustCallChecker;
import org.checkerframework.checker.mustcall.MustCallNoCreatesMustCallForChecker;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.MustCall;
import org.checkerframework.checker.mustcall.qual.MustCallUnknown;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsAnnotatedTypeFactory;
import org.checkerframework.checker.rlccalledmethods.RLCCalledMethodsChecker;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.source.SourceChecker;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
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

  /**
   * Returns true if an argument after the given one in the given invocation assigns to the variable
   * or field that the given argument reads. For example, returns true for argument 0 of {@code
   * take(x, (x = y).size())}.
   *
   * <p>Java evaluates arguments from left to right, so the callee receives the value that the
   * variable had before the reassignment. After the arguments are evaluated, the variable refers to
   * a different value, so ownership must not be transferred from the variable at the call. A
   * self-assignment, as in {@code take(x, (x = x).size())}, is not a reassignment.
   *
   * @param invocation a method invocation or object creation tree, or null
   * @param index the index of an argument of {@code invocation}
   * @return true if an argument after argument {@code index} of {@code invocation} assigns to the
   *     variable that argument {@code index} reads
   */
  public static boolean isReassignedByLaterArgument(@Nullable Tree invocation, int index) {
    return isReassignedByLaterArgument(invocation, index, Integer.MAX_VALUE);
  }

  /**
   * Returns true if an argument of {@code invocation} whose index is greater than {@code index} and
   * less than {@code end} assigns to the variable or field that argument {@code index} reads. For
   * example, for {@code take(x, (x = y).size(), x)}, returns true for index 0 and end 2, because
   * argument 0 and argument 2 evaluate to different values. A self-assignment, as in {@code take(x,
   * (x = x).size(), x)}, is not a reassignment.
   *
   * @param invocation a method invocation or object creation tree, or null
   * @param index the index of an argument of {@code invocation}
   * @param end an index greater than {@code index}; this method examines only the arguments before
   *     it
   * @return true if an argument of {@code invocation} whose index is greater than {@code index} and
   *     less than {@code end} assigns to the variable that argument {@code index} reads
   */
  public static boolean isReassignedByLaterArgument(@Nullable Tree invocation, int index, int end) {
    List<? extends ExpressionTree> args;
    if (invocation instanceof MethodInvocationTree methodInvocation) {
      args = methodInvocation.getArguments();
    } else if (invocation instanceof NewClassTree newClass) {
      args = newClass.getArguments();
    } else {
      return false;
    }
    int stop = Math.min(end, args.size());
    if (index < 0 || index >= stop - 1) {
      return false;
    }
    return isAssignedByAnyOf(args.get(index), args.subList(index + 1, stop));
  }

  /**
   * Returns true if an argument of the given invocation assigns to the variable or field that its
   * receiver reads. For example, returns true for {@code x.add((x = y).size(), r)}. Java evaluates
   * the receiver before the arguments, so the invocation operates on the value that the variable
   * had before the reassignment. A self-assignment, as in {@code x.add((x = x).size(), r)}, is not
   * a reassignment.
   *
   * @param invocation a method invocation
   * @return true if an argument of {@code invocation} assigns to the variable that its receiver
   *     reads
   */
  public static boolean isReceiverReassignedByArgument(MethodInvocationTree invocation) {
    ExpressionTree receiver = TreeUtils.getReceiverTree(invocation);
    return receiver != null && isAssignedByAnyOf(receiver, invocation.getArguments());
  }

  /**
   * Returns true if one of {@code trees} assigns to the variable or field that {@code expr} reads,
   * other than by a self-assignment such as {@code x = x}.
   *
   * @param expr an expression
   * @param trees trees that are evaluated after {@code expr}
   * @return true if one of {@code trees} assigns to the variable or field that {@code expr} reads
   */
  private static boolean isAssignedByAnyOf(
      ExpressionTree expr, List<? extends ExpressionTree> trees) {
    ExpressionTree variable = TreeUtils.withoutParensOrCasts(expr);
    if (!(variable instanceof IdentifierTree || variable instanceof MemberSelectTree)) {
      return false;
    }
    JavaExpression exprJE = JavaExpression.fromTree(variable);
    TreeScanner<Boolean, Void> assignmentFinder =
        new TreeScanner<Boolean, Void>() {
          @Override
          public Boolean visitAssignment(AssignmentTree tree, Void p) {
            // A self-assignment such as `x = x` does not change what the variable refers to.
            if (exprJE.equals(JavaExpression.fromTree(tree.getVariable()))
                && !exprJE.equals(
                    JavaExpression.fromTree(
                        TreeUtils.withoutParensOrCasts(tree.getExpression())))) {
              return true;
            }
            return super.visitAssignment(tree, p);
          }

          @Override
          public Boolean visitMethod(MethodTree tree, Void p) {
            // The body of a method of an anonymous class, as in `new Resource() { void m() { x =
            // y; } }`, runs only when the method is invoked, not when the argument is evaluated.
            return false;
          }

          @Override
          public Boolean visitLambdaExpression(LambdaExpressionTree tree, Void p) {
            // The body of a lambda, as in `() -> { x = y; }`, runs only when the lambda is
            // invoked, not when the argument is evaluated.
            return false;
          }

          @Override
          public Boolean reduce(@Nullable Boolean r1, @Nullable Boolean r2) {
            return Boolean.TRUE.equals(r1) || Boolean.TRUE.equals(r2);
          }
        };
    for (ExpressionTree tree : trees) {
      if (Boolean.TRUE.equals(assignmentFinder.scan(tree, null))) {
        return true;
      }
    }
    return false;
  }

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
  public static ResourceLeakChecker getResourceLeakChecker(
      @Nullable SourceChecker referenceChecker) {
    if (referenceChecker instanceof ResourceLeakChecker rlc) {
      return rlc;
    } else if (referenceChecker instanceof RLCCalledMethodsChecker
        || referenceChecker instanceof CollectionOwnershipChecker
        || referenceChecker instanceof MustCallChecker) {
      return getResourceLeakChecker(referenceChecker.getParentChecker());
    } else {
      throw new TypeSystemError(
          "Bad argument to ResourceLeakUtils#getResourceLeakChecker(): "
              + (referenceChecker == null ? "null" : referenceChecker.getClass().getSimpleName()));
    }
  }

  /**
   * Given a checker part of the resource leak ecosystem, returns the {@link
   * MustCallAnnotatedTypeFactory} in the checker hierarchy.
   *
   * @param referenceChecker the checker to retrieve the {@link MustCallAnnotatedTypeFactory} from
   * @return the {@link MustCallAnnotatedTypeFactory} in the checker hierarchy
   */
  public static MustCallAnnotatedTypeFactory getMustCallAnnotatedTypeFactory(
      @Nullable SourceChecker referenceChecker) {
    if (referenceChecker instanceof MustCallChecker mcc) {
      return (MustCallAnnotatedTypeFactory) mcc.getTypeFactory();
    } else if (referenceChecker instanceof CollectionOwnershipChecker) {
      return getMustCallAnnotatedTypeFactory(
          referenceChecker.getSubchecker(RLCCalledMethodsChecker.class));
    } else if (referenceChecker instanceof RLCCalledMethodsChecker) {
      // getSubchecker matches exact classes; check MustCallNoCreatesMustCallForChecker separately.
      MustCallChecker mcc = referenceChecker.getSubchecker(MustCallChecker.class);
      return getMustCallAnnotatedTypeFactory(
          mcc != null
              ? mcc
              : referenceChecker.getSubchecker(MustCallNoCreatesMustCallForChecker.class));
    } else if (referenceChecker instanceof ResourceLeakChecker) {
      return getMustCallAnnotatedTypeFactory(
          referenceChecker.getSubchecker(CollectionOwnershipChecker.class));
    } else {
      throw new IllegalArgumentException(
          "Argument referenceChecker to"
              + " ResourceLeakUtils#getMustCallAnnotatedTypeFactory(referenceChecker) expected to"
              + " be an RLC checker but is "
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
  public static RLCCalledMethodsChecker getRLCCalledMethodsChecker(
      @Nullable SourceChecker referenceChecker) {
    if (referenceChecker instanceof RLCCalledMethodsChecker rlccmc) {
      return rlccmc;
    } else if (referenceChecker instanceof ResourceLeakChecker) {
      return getRLCCalledMethodsChecker(
          referenceChecker.getSubchecker(CollectionOwnershipChecker.class));
    } else if (referenceChecker instanceof CollectionOwnershipChecker) {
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
   * Given a type factory that is part of the resource leak checker hierarchy, returns the {@link
   * RLCCalledMethodsAnnotatedTypeFactory} in the checker hierarchy.
   *
   * @param referenceAtf the type factory to retrieve the {@link
   *     RLCCalledMethodsAnnotatedTypeFactory} from; must be part of the Resource Leak hierarchy
   * @return the {@link RLCCalledMethodsAnnotatedTypeFactory} in the checker hierarchy
   */
  public static RLCCalledMethodsAnnotatedTypeFactory getRLCCalledMethodsAnnotatedTypeFactory(
      AnnotatedTypeFactory referenceAtf) {
    return getRLCCalledMethodsAnnotatedTypeFactory(referenceAtf.getChecker());
  }

  /**
   * Given a checker that is part of the resource leak checker hierarchy, returns the {@link
   * RLCCalledMethodsAnnotatedTypeFactory} in the hierarchy.
   *
   * @param referenceChecker the checker to retrieve the {@link
   *     RLCCalledMethodsAnnotatedTypeFactory} from; must be part of the Resource Leak hierarchy
   * @return the {@link RLCCalledMethodsAnnotatedTypeFactory} in the hierarchy
   */
  public static RLCCalledMethodsAnnotatedTypeFactory getRLCCalledMethodsAnnotatedTypeFactory(
      SourceChecker referenceChecker) {
    return (RLCCalledMethodsAnnotatedTypeFactory)
        getRLCCalledMethodsChecker(referenceChecker).getTypeFactory();
  }

  /**
   * Given a checker part of the resource leak ecosystem, returns the {@link
   * CollectionOwnershipAnnotatedTypeFactory} in the checker hierarchy.
   *
   * @param referenceChecker the checker to retrieve the {@link
   *     CollectionOwnershipAnnotatedTypeFactory} from
   * @return the {@link CollectionOwnershipAnnotatedTypeFactory} in the checker hierarchy
   */
  public static CollectionOwnershipAnnotatedTypeFactory getCollectionOwnershipAnnotatedTypeFactory(
      @Nullable SourceChecker referenceChecker) {
    if (referenceChecker instanceof CollectionOwnershipChecker coc) {
      return (CollectionOwnershipAnnotatedTypeFactory) coc.getTypeFactory();
    } else if (referenceChecker instanceof RLCCalledMethodsChecker
        || referenceChecker instanceof MustCallChecker) {
      return getCollectionOwnershipAnnotatedTypeFactory(referenceChecker.getParentChecker());
    } else if (referenceChecker instanceof ResourceLeakChecker) {
      return getCollectionOwnershipAnnotatedTypeFactory(
          referenceChecker.getSubchecker(CollectionOwnershipChecker.class));
    } else {
      throw new IllegalArgumentException(
          "Argument referenceChecker to"
              + " ResourceLeakUtils#getCollectionOwnershipAnnotatedTypeFactory(referenceChecker)"
              + " expected to be an RLC checker but is "
              + (referenceChecker == null ? "null" : referenceChecker.getClass().getSimpleName()));
    }
  }

  /**
   * Given a type factory part of the resource leak ecosystem, returns the {@link
   * CollectionOwnershipAnnotatedTypeFactory} in the checker hierarchy.
   *
   * @param referenceAtf the type factory to retrieve the {@link
   *     CollectionOwnershipAnnotatedTypeFactory} from
   * @return the {@link CollectionOwnershipAnnotatedTypeFactory} in the checker hierarchy
   */
  public static CollectionOwnershipAnnotatedTypeFactory getCollectionOwnershipAnnotatedTypeFactory(
      AnnotatedTypeFactory referenceAtf) {
    return getCollectionOwnershipAnnotatedTypeFactory(referenceAtf.getChecker());
  }

  /**
   * Returns true if the given {@link TypeMirror} is a java.lang.Iterable, java.util.Iterator, or
   * java.util.Map subtype, or a type variable or intersection type that is bounded by one, such as
   * {@code C} in {@code <C extends List<Socket>>}.
   *
   * @param type the TypeMirror
   * @param env the processing environment
   * @return true if type is subtype of a java.lang.Iterable, java.util.Iterator, or java.util.Map,
   *     or is bounded by one
   */
  public static boolean isCollection(@Nullable TypeMirror type, ProcessingEnvironment env) {
    if (type == null) {
      return false;
    }
    for (TypeMirror bound : upperBounds(type)) {
      if (isSubtypeOf(bound, Iterable.class, env)
          || isSubtypeOf(bound, Iterator.class, env)
          || isSubtypeOf(bound, Map.class, env)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given {@link TypeMirror} is a java.util.Iterator subtype, or a type
   * variable or intersection type that is bounded by one, such as {@code I} in {@code <I extends
   * Iterator<Socket>>}.
   *
   * @param type the TypeMirror
   * @param env the processing environment
   * @return true if type is a java.util.Iterator
   */
  public static boolean isIterator(@Nullable TypeMirror type, ProcessingEnvironment env) {
    if (type == null) {
      return false;
    }
    for (TypeMirror bound : upperBounds(type)) {
      if (isSubtypeOf(bound, Iterator.class, env)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the types that bound the values of the given type: the type itself, or the upper bound
   * of a type variable, or each type of an intersection type. For example, the result for {@code C}
   * in {@code <C extends List<Resource> & RandomAccess>} is {@code List<Resource>} and {@code
   * RandomAccess}.
   *
   * @param type a type
   * @return the types that bound the values of {@code type}; none of them is a type variable or an
   *     intersection type
   */
  private static List<TypeMirror> upperBounds(TypeMirror type) {
    while (type.getKind() == TypeKind.TYPEVAR) {
      type = ((TypeVariable) type).getUpperBound();
    }
    if (type instanceof IntersectionType intersection) {
      List<TypeMirror> result = new ArrayList<>();
      for (TypeMirror bound : intersection.getBounds()) {
        result.addAll(upperBounds(bound));
      }
      return result;
    }
    return List.of(type);
  }

  /**
   * Returns true if the given type is a declared type whose erasure is a subtype of the given
   * class.
   *
   * @param type a type
   * @param clazz a class
   * @param env the processing environment
   * @return true if the given type is a declared type whose erasure is a subtype of {@code clazz}
   */
  private static boolean isSubtypeOf(
      @Nullable TypeMirror type, Class<?> clazz, ProcessingEnvironment env) {
    return type != null
        && type.getKind() == TypeKind.DECLARED
        && TypesUtils.isErasedSubtype(
            type,
            TypesUtils.typeFromClass(clazz, env.getTypeUtils(), env.getElementUtils()),
            env.getTypeUtils());
  }

  /**
   * Returns the element type of the given collection type: the type argument of its {@code
   * Iterable} or {@code Iterator} supertype. For example, it is {@code Resource} for {@code
   * List<Resource>}, for {@code ConcurrentHashMap.KeySetView<Resource, Boolean>}, and for a class
   * that extends {@code ArrayList<Resource>}.
   *
   * <p>The element type comes from the {@code Iterable} or {@code Iterator} supertype because a
   * collection's own type arguments may not include it, or may include others: {@code
   * KeySetView<Resource, Boolean>} has two type arguments, and a class that implements {@code
   * Iterable<Resource>} may have none.
   *
   * <p>The element type of a type variable is the element type of its upper bound. The element type
   * of an intersection type is the element type of the first of its types that has one.
   *
   * @param type a type
   * @param env the processing environment
   * @return the element type of the given type, or null if it is not an {@code Iterable} or {@code
   *     Iterator} with a type argument, as for a {@code Map}
   */
  public static @Nullable TypeMirror getCollectionElementType(
      TypeMirror type, ProcessingEnvironment env) {
    // A type variable such as `C` in `<C extends List<Resource>>` has the element type of its
    // upper bound.
    for (TypeMirror bound : upperBounds(type)) {
      if (bound.getKind() != TypeKind.DECLARED) {
        continue;
      }
      for (Class<?> clazz : List.of(Iterable.class, Iterator.class)) {
        TypeMirror asSuper =
            TypesUtils.asSuper(
                bound,
                TypesUtils.typeFromClass(clazz, env.getTypeUtils(), env.getElementUtils()),
                env);
        if (asSuper instanceof DeclaredType declaredType
            && declaredType.getTypeArguments().size() == 1) {
          return declaredType.getTypeArguments().get(0);
        }
      }
    }
    return null;
  }

  /**
   * Returns the index of the type parameter of the given class that is its element type, as defined
   * by {@link #getCollectionElementType}, or -1 if its element type is not one of its type
   * parameters. For example, it is 0 for {@code ArrayList<E>} and for {@code KeySetView<K, V>}.
   *
   * @param classElt a class or interface
   * @param env the processing environment
   * @return the index of the type parameter that is the element type of the class, or -1
   */
  public static int collectionElementTypeParameterIndex(
      TypeElement classElt, ProcessingEnvironment env) {
    TypeMirror elementType = getCollectionElementType(classElt.asType(), env);
    return elementType instanceof TypeVariable typeVariable
        ? classElt.getTypeParameters().indexOf(typeVariable.asElement())
        : -1;
  }

  /**
   * Returns the type argument of the given type that is its element type, as defined by {@link
   * #getCollectionElementType}. For example, it is {@code Socket} for {@code List<Socket>} and for
   * {@code KeySetView<Socket, Boolean>}. If a supertype fixes the element type, it is the type
   * argument of that supertype: for example, it is {@code @MustCall("close") Token} for {@code
   * TokenList}, where {@code TokenList extends ArrayList<@MustCall("close") Token>}. Returns null
   * if the type is not a collection, is raw, or has no type argument that is its element type.
   *
   * <p>The element type of a type variable is the element type of its upper bound, as for {@code C}
   * in {@code <C extends List<@MustCall("close") Token>>}. The element type of an intersection type
   * is the element type of the first of its types that has one.
   *
   * @param type a type
   * @param env the processing environment
   * @return the type argument of {@code type} that is its element type, or null
   */
  public static @Nullable AnnotatedTypeMirror getCollectionElementTypeArgument(
      AnnotatedTypeMirror type, ProcessingEnvironment env) {
    if (type instanceof AnnotatedTypeVariable typeVariable) {
      // A type variable such as `C` in `<C extends List<@MustCall("close") Token>>` has the
      // element type of its upper bound.
      return getCollectionElementTypeArgument(typeVariable.getUpperBound(), env);
    }
    if (type instanceof AnnotatedIntersectionType intersection) {
      for (AnnotatedTypeMirror bound : intersection.getBounds()) {
        AnnotatedTypeMirror result = getCollectionElementTypeArgument(bound, env);
        if (result != null) {
          return result;
        }
      }
      return null;
    }
    if (!(type instanceof AnnotatedDeclaredType declaredType)) {
      return null;
    }
    TypeElement classElt = TypesUtils.getTypeElement(declaredType.getUnderlyingType());
    if (classElt == null) {
      return null;
    }
    int elementIndex = collectionElementTypeParameterIndex(classElt, env);
    if (elementIndex < 0 && getCollectionElementType(classElt.asType(), env) != null) {
      // The element type is fixed by a supertype, as for `TokenList extends
      // ArrayList<@MustCall("close") Token>`.  The annotated supertype has the type argument's
      // annotations, including ones that a stub file declares.
      for (AnnotatedDeclaredType supertype : declaredType.directSupertypes()) {
        AnnotatedTypeMirror result = getCollectionElementTypeArgument(supertype, env);
        if (result != null) {
          return result;
        }
      }
      return null;
    }
    List<? extends AnnotatedTypeMirror> typeArgs = declaredType.getTypeArguments();
    return elementIndex >= 0 && typeArgs.size() == classElt.getTypeParameters().size()
        ? typeArgs.get(elementIndex)
        : null;
  }

  /**
   * Safely extract the values of a given element in an {@link AnnotationMirror}. Returns the list
   * of such values and the empty list if the element is not present.
   *
   * @param anno the annotation to extract values from
   * @param element the element to access from the annotation
   * @return the list of values of the given element in the given annotation and the empty list if
   *     it is not present
   */
  public static List<String> getValuesInAnno(AnnotationMirror anno, ExecutableElement element) {
    if (anno == null) {
      throw new BugInCF("Annotation " + anno + " must not be null.");
    } else {
      AnnotationValue av = anno.getElementValues().get(element);
      if (av == null) {
        return new ArrayList<String>();
      } else {
        return AnnotationUtils.annotationValueToList(av, String.class);
      }
    }
  }

  /**
   * Returns the list of mustcall obligations for the given {@code TypeMirror} upper bound (either
   * the type variable itself if it is concrete or the upper bound if its a wildcard or generic).
   * The upper bound of a type variable or wildcard may itself be a type variable, as for {@code T}
   * in {@code <R extends Closeable, T extends R>}; this method uses its upper bound in turn. For a
   * wildcard {@code ? super X}, this method uses {@code X}, as the Must Call Checker does for
   * {@code ? super T}. For the wildcard {@code ?}, which has no bound, it returns null. The
   * obligations of an intersection type, such as the upper bound of {@code T} in {@code <T extends
   * Socket & Comparable<T>>}, are those of all its bounds.
   *
   * @param type the {@code TypeMirror}
   * @param mcAtf the {@code MustCallAnnotatedTypeFactory} to get the {@code MustCall} type
   * @return the list of mustcall obligations for the upper bound of {@code type} or null if the
   *     upper bound is null
   */
  public static @Nullable List<String> getMcValues(
      TypeMirror type, MustCallAnnotatedTypeFactory mcAtf) {
    // Replace a type variable or wildcard with its upper bound, until the type is neither or is
    // annotated, as the use `@MustCall("close") T` and the bound in `T extends @MustCall("close")
    // R` are.
    while ((type instanceof TypeVariable || type instanceof WildcardType)
        && !AnnotationUtils.containsSameByClass(type.getAnnotationMirrors(), MustCall.class)
        && !hasManualMustCallUnknownAnno(type)) {
      if (type instanceof TypeVariable typeVariable) {
        type = typeVariable.getUpperBound();
      } else {
        WildcardType wildcard = (WildcardType) type;
        type =
            wildcard.getExtendsBound() != null
                ? wildcard.getExtendsBound()
                : wildcard.getSuperBound();
      }
      if (type == null) {
        // There is no bound, as for the wildcard `?`.
        return null;
      }
    }

    if (type instanceof IntersectionType intersectionType) {
      Set<String> result = new LinkedHashSet<>();
      for (TypeMirror bound : intersectionType.getBounds()) {
        List<String> boundValues = getMcValues(bound, mcAtf);
        if (boundValues != null) {
          result.addAll(boundValues);
        }
      }
      return new ArrayList<>(result);
    }

    AnnotationMirror manualAnno =
        AnnotationUtils.getAnnotationByClass(type.getAnnotationMirrors(), MustCall.class);
    AnnotationMirror manualMcUnknownAnno =
        AnnotationUtils.getAnnotationByClass(type.getAnnotationMirrors(), MustCallUnknown.class);
    if (manualAnno != null) {
      return getValuesInAnno(manualAnno, mcAtf.getMustCallValueElement());
    }
    if (manualMcUnknownAnno != null) {
      return Collections.singletonList(CollectionOwnershipAnnotatedTypeFactory.UNKNOWN_METHOD_NAME);
    }

    TypeElement typeElement = TypesUtils.getTypeElement(type);
    if (typeElement == null) {
      return new ArrayList<>();
    }
    AnnotationMirror imcAnnotation =
        mcAtf.getDeclAnnotation(typeElement, InheritableMustCall.class);
    AnnotationMirror mcAnnotation = mcAtf.getDeclAnnotation(typeElement, MustCall.class);
    AnnotationMirror mcUnknownAnnotation =
        mcAtf.getDeclAnnotation(typeElement, MustCallUnknown.class);
    if (mcAnnotation != null) {
      return getValuesInAnno(mcAnnotation, mcAtf.getMustCallValueElement());
    }
    if (imcAnnotation != null) {
      return getValuesInAnno(imcAnnotation, mcAtf.getInheritableMustCallValueElement());
    }
    if (mcUnknownAnnotation != null) {
      return Collections.singletonList(CollectionOwnershipAnnotatedTypeFactory.UNKNOWN_METHOD_NAME);
    }
    return new ArrayList<>();
  }

  /**
   * Returns the list of mustcall obligations for the given {@code AnnotatedTypeMirror} upper bound
   * (either the type variable itself if it is concrete or the upper bound if it's a wildcard or
   * generic). The obligations of an intersection type, such as the upper bound of {@code T} in
   * {@code <T extends Socket & Comparable<T>>}, are those of all its bounds.
   *
   * @param type the {@code AnnotatedTypeMirror}
   * @param mcAtf the {@code MustCallAnnotatedTypeFactory} to get the {@code MustCall} type
   * @return the list of mustcall obligations for the upper bound of {@code type}
   */
  public static List<String> getMcValues(
      AnnotatedTypeMirror type, MustCallAnnotatedTypeFactory mcAtf) {
    if (type instanceof AnnotatedIntersectionType) {
      // The bounds of an annotated intersection type all have the qualifier of the intersection,
      // which can omit the obligations of some bounds, so use the unannotated bounds.
      List<String> result = getMcValues(type.getUnderlyingType(), mcAtf);
      return result == null ? Collections.emptyList() : result;
    }
    List<String> result;
    AnnotationMirror anno = type.getAnnotationInHierarchy(mcAtf.TOP);
    if (anno == null) {
      result = Collections.emptyList();
    } else if (AnnotationUtils.areSameByName(anno, mcAtf.TOP)) {
      result =
          Collections.singletonList(CollectionOwnershipAnnotatedTypeFactory.UNKNOWN_METHOD_NAME);
    } else {
      result = getValuesInAnno(anno, mcAtf.getMustCallValueElement());
    }
    if (type instanceof AnnotatedTypeVariable typeVariable
        && typeVariable.getPrimaryAnnotationInHierarchy(mcAtf.TOP) == null) {
      // The qualifier of a type variable whose upper bound is an intersection type, such as `T` in
      // `<T extends Socket & Comparable<T>>`, can omit the obligations of some of the bounds.  A
      // qualifier on the use, as in `@MustCall({}) T`, overrides the bounds, as in the
      // `TypeMirror` overload of this method.
      AnnotatedTypeMirror upperBound = typeVariable.getUpperBound();
      while (upperBound instanceof AnnotatedTypeVariable boundVariable) {
        upperBound = boundVariable.getUpperBound();
      }
      if (upperBound instanceof AnnotatedIntersectionType) {
        Set<String> withBounds = new LinkedHashSet<>(result);
        withBounds.addAll(getMcValues(upperBound, mcAtf));
        result = new ArrayList<>(withBounds);
      }
    }
    return result;
  }

  /**
   * Returns true if the passed {@code TypeMirror} has a manual {@code MustCallUnknown} annotation.
   *
   * @param typeMirror the {@code TypeMirror}
   * @return true if the passed {@code TypeMirror} has a manual {@code MustCallUnknown} annotation
   */
  public static boolean hasManualMustCallUnknownAnno(TypeMirror typeMirror) {
    if (typeMirror == null) {
      return false;
    }
    for (AnnotationMirror paramAnno : typeMirror.getAnnotationMirrors()) {
      if (AnnotationUtils.areSameByName(paramAnno, MustCallUnknown.class.getCanonicalName())) {
        return true;
      }
    }
    return false;
  }
}
