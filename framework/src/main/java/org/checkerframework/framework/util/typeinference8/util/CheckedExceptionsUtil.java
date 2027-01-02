package org.checkerframework.framework.util.typeinference8.util;

import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.tree.JCTree.JCTry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.UnionType;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/** Util for checked exception constraints. */
public final class CheckedExceptionsUtil {

  /** Don't use. */
  private CheckedExceptionsUtil() {}

  /**
   * A checked exception that a functional expression can throw, viewed both as a {@link TypeMirror}
   * and as an {@link AnnotatedTypeMirror}. For a lambda, these are the checked exceptions that the
   * lambda body can throw; for a method reference, they are the checked exceptions in the throws
   * clause of the compile-time declaration.
   *
   * <p>For an exception thrown by an explicit method invocation, {@code javaType} is the exception
   * type as declared by the invoked method, whereas {@code annotatedType} is the exception type of
   * the invocation, in which the method's type variables have been substituted.
   *
   * @param javaType the exception type
   * @param annotatedType the exception type, with annotations
   */
  public record ThrownCheckedException(TypeMirror javaType, AnnotatedTypeMirror annotatedType) {}

  /**
   * Returns the checked exception types that can be thrown by the lambda.
   *
   * @param lambda an expression
   * @param context inference context
   * @return the checked exception types that can be thrown by the lambda
   */
  public static List<ThrownCheckedException> thrownCheckedExceptions(
      LambdaExpressionTree lambda, Java8InferenceContext context) {
    // Scan the body rather than the lambda itself, because the visitor stops at a nested lambda.
    return nullToEmptyList(new CheckedExceptionVisitor(context).scan(lambda.getBody(), null));
  }

  /**
   * Helper class for gathering the types of checked exceptions that a lambda body can throw. See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-11.html#jls-11.2.2">JLS section
   * 11.2.2</a>.
   *
   * <p>Apply this visitor to the body of the lambda, not to the lambda itself. The visitor does not
   * descend into a nested lambda or class body, because an exception thrown there is attributed to
   * that construct rather than to the lambda being scanned.
   */
  private static final class CheckedExceptionVisitor
      extends TreeScanner<@Nullable List<ThrownCheckedException>, Void> {

    /** The context. */
    private final Java8InferenceContext context;

    /**
     * A map from an effectively final exception parameter {@code e} to the checked exceptions that
     * the statement {@code throw e;} can throw. By JLS 11.2.2, they are the exceptions that reach
     * the catch clause from the {@code try} block, not every exception of the declared type of
     * {@code e}.
     *
     * <p>If an exception parameter is not a key in this map, then {@code throw e;} can throw any
     * exception of the declared type of {@code e}. In particular, that is the case for an exception
     * parameter that the lambda being scanned captures from an enclosing {@code catch} clause. This
     * is consistent with javac, whose inference analyzes each lambda body separately and therefore
     * uses the declared type of a captured exception parameter.
     *
     * <p>Each value is a set rather than a list because each {@code throw e;} statement propagates
     * the whole value to the enclosing {@code try} statement. If duplicates were retained, their
     * number could be exponential in the nesting depth of {@code try} statements.
     */
    private final Map<Element, Set<ThrownCheckedException>> rethrownExceptions = new HashMap<>();

    /**
     * Creates the visitor.
     *
     * @param context the context
     */
    private CheckedExceptionVisitor(Java8InferenceContext context) {
      this.context = context;
    }

    @Override
    public List<ThrownCheckedException> reduce(
        List<ThrownCheckedException> r1, List<ThrownCheckedException> r2) {
      if (r1 == null) {
        return r2;
      }
      if (r2 == null) {
        return r1;
      }
      r1.addAll(r2);
      return r1;
    }

    /**
     * {@inheritDoc}
     *
     * <p>An exception thrown by the body of a nested lambda is attributed to the nested lambda, so
     * this method returns null without scanning the nested lambda.
     */
    @Override
    public @Nullable List<ThrownCheckedException> visitLambdaExpression(
        LambdaExpressionTree node, Void aVoid) {
      return null;
    }

    /**
     * {@inheritDoc}
     *
     * <p>An exception thrown within a class body is attributed to the method, constructor, or
     * initializer that throws it, so this method returns null without scanning the class body.
     *
     * <p>JLS 11.2.1 does attribute to a class instance creation expression the exceptions that the
     * instance initializers of its anonymous class body throw. That does not matter here, because
     * javac's inference does not do so either: javac rejects a lambda whose only checked exception
     * comes from the instance initializer of an anonymous class, unless the type argument is given
     * explicitly.
     */
    @Override
    public @Nullable List<ThrownCheckedException> visitClass(ClassTree node, Void aVoid) {
      return null;
    }

    @Override
    public @Nullable List<ThrownCheckedException> visitTry(TryTree node, Void aVoid) {
      List<ThrownCheckedException> finallyResults = scan(node.getFinallyBlock(), aVoid);
      // javac's flow analysis, which runs before any checker does, sets this field.
      if (node.getFinallyBlock() != null && !((JCTry) node).finallyCanCompleteNormally) {
        // The `finally` block discards every exception thrown by the rest of the statement.
        return finallyResults;
      }

      List<ThrownCheckedException> results = scan(node.getBlock(), aVoid);
      if (results == null) {
        results = new ArrayList<>();
      }
      // The catch clauses catch exceptions thrown by the resource expressions and by the implicit
      // calls to `close()`, so collect those before removing the caught exceptions.
      results.addAll(nullToEmptyList(scan(node.getResources(), aVoid)));
      for (Tree resource : node.getResources()) {
        addCheckedExceptionsOfClose(resource, results);
      }

      for (CatchTree catchTree : node.getCatches()) {
        VariableTree parameter = catchTree.getParameter();
        TypeMirror caughtType = TreeUtils.typeOf(parameter);
        VariableElement parameterElement = TreeUtils.elementFromDeclaration(parameter);
        if (parameterElement != null && ElementUtils.isEffectivelyFinal(parameterElement)) {
          Set<ThrownCheckedException> rethrown = new LinkedHashSet<>();
          addCaughtExceptions(caughtType, results, rethrown);
          rethrownExceptions.put(parameterElement, rethrown);
        }
        // Remove any type that would be caught.
        removeAssignable(caughtType, results);
      }
      // The catch clauses do not catch exceptions thrown by the catch blocks or the finally block.
      results.addAll(nullToEmptyList(scan(node.getCatches(), aVoid)));
      results.addAll(nullToEmptyList(finallyResults));

      return results;
    }

    /**
     * Adds to {@code result} each checked exception that a catch clause can catch. If a thrown
     * exception type is a supertype of the caught type, then the exception that is caught has the
     * caught type, with the annotations of the thrown exception type.
     *
     * @param caughtType the declared type of the exception parameter of a catch clause
     * @param thrownExceptions the exceptions that reach the catch clause
     * @param result the set to add to; side-effected by this method
     */
    private void addCaughtExceptions(
        TypeMirror caughtType,
        List<ThrownCheckedException> thrownExceptions,
        Set<ThrownCheckedException> result) {
      if (caughtType.getKind() == TypeKind.UNION) {
        for (TypeMirror altern : ((UnionType) caughtType).getAlternatives()) {
          addCaughtExceptions(altern, thrownExceptions, result);
        }
        return;
      }
      Types types = context.env.getTypeUtils();
      for (ThrownCheckedException thrown : thrownExceptions) {
        // Use the type in which the type variables of the invoked method were substituted.
        TypeMirror thrownType = thrown.annotatedType().getUnderlyingType();
        if (types.isAssignable(thrownType, caughtType)) {
          if (isCheckedException(thrownType, context)) {
            result.add(thrown);
          }
        } else if (types.isAssignable(caughtType, TypesUtils.upperBound(thrownType))) {
          // A thrown type variable can be instantiated by any subtype of its upper bound, so the
          // catch clause can catch a thrown exception whose type is a type variable.
          if (isCheckedException(caughtType, context)) {
            AnnotatedTypeMirror annotatedCaughtType =
                AnnotatedTypeMirror.createType(caughtType, context.typeFactory, false);
            annotatedCaughtType.addAnnotations(
                AnnotatedTypes.findEffectiveAnnotations(
                    context.typeFactory.getQualifierHierarchy(), thrown.annotatedType()));
            result.add(new ThrownCheckedException(caughtType, annotatedCaughtType));
          }
        }
      }
    }

    /**
     * Adds to {@code result} each checked exception that the implicit call to {@code close()} on
     * {@code resource} can throw.
     *
     * <p>If the resource's type is an intersection type, as in {@code var r = (A & B) a;}, then
     * javac behaves as if there were a separate call to {@code close()} on each bound that is an
     * {@code AutoCloseable}. This method does the same. (By contrast, javac makes one call if the
     * resource's type is a type variable whose bound is an intersection type.)
     *
     * @param resource a resource of a try-with-resources statement: a variable declaration or an
     *     expression
     * @param result the list to add to; side-effected by this method
     */
    private void addCheckedExceptionsOfClose(Tree resource, List<ThrownCheckedException> result) {
      AnnotatedTypeMirror resourceType = context.typeFactory.getAnnotatedType(resource);
      if (resourceType instanceof AnnotatedIntersectionType intersection) {
        TypeMirror autoCloseable =
            context.env.getElementUtils().getTypeElement("java.lang.AutoCloseable").asType();
        for (AnnotatedTypeMirror bound : intersection.getBounds()) {
          if (context.env.getTypeUtils().isSubtype(bound.getUnderlyingType(), autoCloseable)) {
            addCheckedExceptionsOfClose(resource, bound, result);
          }
        }
      } else {
        addCheckedExceptionsOfClose(resource, resourceType, result);
      }
    }

    /**
     * Adds to {@code result} each checked exception that a call to {@code close()} on an expression
     * of type {@code annotatedType} can throw.
     *
     * <p>If the type inherits multiple abstract declarations of {@code close()}, then the call can
     * throw only the exceptions that all of their throws clauses permit (JLS 15.12.2.5).
     *
     * @param resource a resource of a try-with-resources statement; used for diagnostics.
     * @param annotatedType the type of {@code resource}, or one of the type's bounds if the type is
     *     an intersection type
     * @param result the list to add to; side-effected by this method
     */
    private void addCheckedExceptionsOfClose(
        Tree resource, AnnotatedTypeMirror annotatedType, List<ThrownCheckedException> result) {
      TypeMirror resourceType = annotatedType.getUnderlyingType();
      ExecutableElement closeMethod =
          ElementUtils.resolveNoArgumentCall(resourceType, "close", context.env);
      if (closeMethod == null) {
        throw new BugInCF("no close method for %s of type %s", resource, resourceType);
      }
      // Capture only once, because each capture creates distinct type variables. Thrown types that
      // mention type variables from different captures would be unrelated.
      AnnotatedTypeMirror annotatedResourceType = captureReceiver(annotatedType);
      List<? extends AnnotatedTypeMirror> thrownTypes =
          thrownTypesAsMemberOf(annotatedResourceType, closeMethod);
      if (closeMethod.getModifiers().contains(Modifier.ABSTRACT)) {
        List<ExecutableElement> closeMethods =
            ElementUtils.getNoArgumentMethods(resourceType, "close", context.env);
        for (ExecutableElement otherMethod : closeMethods) {
          // Ignore overridden methods. An overridden method's throws clause can be narrower than
          // its overrider's, because an override may be unchecked (JLS 8.4.8.3).
          if (!otherMethod.equals(closeMethod) && !isOverriddenByAny(otherMethod, closeMethods)) {
            thrownTypes =
                intersectThrownTypes(
                    thrownTypes, thrownTypesAsMemberOf(annotatedResourceType, otherMethod));
          }
        }
      }
      for (AnnotatedTypeMirror thrownType : thrownTypes) {
        TypeMirror thrownJavaType = thrownType.getUnderlyingType();
        if (isCheckedException(thrownJavaType, context)) {
          result.add(new ThrownCheckedException(thrownJavaType, thrownType));
        }
      }
    }

    /**
     * Returns a type that has the same members as {@code receiverType} and to which capture
     * conversion has been applied. If {@code receiverType} is a type variable, the result is its
     * captured upper bound. If it is an intersection type, each of its bounds is captured.
     *
     * @param receiverType the type of a receiver
     * @return the captured type of the receiver
     */
    private AnnotatedTypeMirror captureReceiver(AnnotatedTypeMirror receiverType) {
      AnnotatedTypeMirror type = receiverType;
      while (type instanceof AnnotatedTypeVariable typeVariable) {
        type = typeVariable.getUpperBound();
      }
      if (type instanceof AnnotatedIntersectionType intersection) {
        AnnotatedIntersectionType result = intersection.shallowCopy();
        result.setBounds(
            CollectionsP.mapList(
                (AnnotatedTypeMirror bound) -> context.typeFactory.applyCaptureConversion(bound),
                intersection.getBounds()));
        return result;
      }
      return context.typeFactory.applyCaptureConversion(type);
    }

    /**
     * Returns true if some element of {@code candidates} overrides {@code method}.
     *
     * @param method a method
     * @param candidates the potential overriders
     * @return true if some element of {@code candidates} overrides {@code method}
     */
    private boolean isOverriddenByAny(
        ExecutableElement method, List<ExecutableElement> candidates) {
      Elements elements = context.env.getElementUtils();
      for (ExecutableElement candidate : candidates) {
        if (elements.overrides(candidate, method, (TypeElement) candidate.getEnclosingElement())) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns the thrown types of {@code method}, viewed as a member of {@code receiverType}.
     *
     * @param receiverType the type of the receiver
     * @param method a method that is a member of {@code receiverType}
     * @return the thrown types of {@code method} as a member of {@code receiverType}
     */
    private List<? extends AnnotatedTypeMirror> thrownTypesAsMemberOf(
        AnnotatedTypeMirror receiverType, ExecutableElement method) {
      return AnnotatedTypes.asMemberOf(
              context.modelTypes, context.typeFactory, receiverType, method)
          .getThrownTypes();
    }

    /**
     * Returns the intersection of two throws clauses: each type in one of them that is a subtype of
     * some type in the other. If a type is in both, the result contains it as it appears in {@code
     * thrownTypes1}.
     *
     * @param thrownTypes1 the types in a throws clause
     * @param thrownTypes2 the types in another throws clause
     * @return the intersection of the two throws clauses
     */
    private List<AnnotatedTypeMirror> intersectThrownTypes(
        List<? extends AnnotatedTypeMirror> thrownTypes1,
        List<? extends AnnotatedTypeMirror> thrownTypes2) {
      List<AnnotatedTypeMirror> result = new ArrayList<>();
      for (AnnotatedTypeMirror thrownType : thrownTypes1) {
        if (isSubtypeOfAny(thrownType, thrownTypes2)) {
          result.add(thrownType);
        }
      }
      for (AnnotatedTypeMirror thrownType : thrownTypes2) {
        if (isSubtypeOfAny(thrownType, thrownTypes1) && !isSubtypeOfAny(thrownType, result)) {
          result.add(thrownType);
        }
      }
      return result;
    }

    /**
     * Returns true if the underlying type of {@code type} is a subtype of that of some element of
     * {@code supertypes}.
     *
     * @param type a type
     * @param supertypes the potential supertypes
     * @return true if {@code type} is a subtype of some element of {@code supertypes}
     */
    private boolean isSubtypeOfAny(
        AnnotatedTypeMirror type, List<? extends AnnotatedTypeMirror> supertypes) {
      Types types = context.env.getTypeUtils();
      for (AnnotatedTypeMirror supertype : supertypes) {
        if (types.isSubtype(type.getUnderlyingType(), supertype.getUnderlyingType())) {
          return true;
        }
      }
      return false;
    }

    /**
     * If any exception in {@code thrownExceptions} is assignable to {@code type}, then removes it
     * from the list.
     *
     * @param type an exception type
     * @param thrownExceptions the thrown exceptions; side-effected by this method
     */
    private void removeAssignable(TypeMirror type, List<ThrownCheckedException> thrownExceptions) {
      if (thrownExceptions.isEmpty()) {
        return;
      }
      if (type.getKind() == TypeKind.UNION) {
        for (TypeMirror altern : ((UnionType) type).getAlternatives()) {
          removeAssignable(altern, thrownExceptions);
        }
      } else {
        Types types = context.env.getTypeUtils();
        // If the declared type is a type variable of the invoked method, then the catch clause
        // might
        // catch the type argument even though it does not catch every instantiation.
        thrownExceptions.removeIf(thrown ->
            types.isAssignable(thrown.javaType(), type)
                || types.isAssignable(thrown.annotatedType().getUnderlyingType(), type));
      }
    }

    @Override
    public List<ThrownCheckedException> visitThrow(ThrowTree node, Void aVoid) {
      List<ThrownCheckedException> result = super.visitThrow(node, aVoid);
      if (result == null) {
        result = new ArrayList<>();
      }
      if (TreeUtils.withoutParens(node.getExpression()) instanceof IdentifierTree identifier) {
        Set<ThrownCheckedException> rethrown =
            rethrownExceptions.get(TreeUtils.elementFromUse(identifier));
        if (rethrown != null) {
          result.addAll(rethrown);
          return result;
        }
      }

      TypeMirror type = TreeUtils.typeOf(node.getExpression());
      if (isCheckedException(type, context)) {
        result.add(
            new ThrownCheckedException(
                type, context.typeFactory.getAnnotatedType(node.getExpression())));
      }
      return result;
    }

    @Override
    public List<ThrownCheckedException> visitMethodInvocation(
        MethodInvocationTree node, Void aVoid) {
      List<ThrownCheckedException> result = super.visitMethodInvocation(node, aVoid);
      if (result == null) {
        result = new ArrayList<>();
      }
      AnnotatedExecutableType method = context.typeFactory.methodFromUse(node).executableType();
      addCheckedExceptions(TreeUtils.elementFromUse(node).getThrownTypes(), method, result);
      return result;
    }

    @Override
    public List<ThrownCheckedException> visitNewClass(NewClassTree node, Void aVoid) {
      List<ThrownCheckedException> result = super.visitNewClass(node, aVoid);
      if (result == null) {
        result = new ArrayList<>();
      }
      AnnotatedExecutableType constructor =
          context.typeFactory.constructorFromUse(node).executableType();
      addCheckedExceptions(TreeUtils.elementFromUse(node).getThrownTypes(), constructor, result);
      return result;
    }

    /**
     * Adds to {@code result} each of {@code declaredThrownTypes} that is a checked exception,
     * paired with the corresponding thrown type of {@code invokedType}.
     *
     * @param declaredThrownTypes the thrown types as declared by the invoked method or constructor
     * @param invokedType the type of the invoked method or constructor
     * @param result the list to add to; side-effected by this method
     */
    private void addCheckedExceptions(
        List<? extends TypeMirror> declaredThrownTypes,
        AnnotatedExecutableType invokedType,
        List<ThrownCheckedException> result) {
      Iterator<AnnotatedTypeMirror> annotatedThrownTypes = invokedType.getThrownTypes().iterator();
      for (TypeMirror declaredThrownType : declaredThrownTypes) {
        AnnotatedTypeMirror annotatedThrownType = annotatedThrownTypes.next();
        if (isCheckedException(declaredThrownType, context)) {
          result.add(new ThrownCheckedException(declaredThrownType, annotatedThrownType));
        }
      }
    }
  }

  /**
   * Returns true iff {@code type} is a checked exception.
   *
   * @param type an exception type to check (that is, Throwable or a subtype of it)
   * @param context the context
   * @return true iff {@code type} is a checked exception
   */
  public static boolean isCheckedException(TypeMirror type, Java8InferenceContext context) {
    Types types = context.env.getTypeUtils();
    return !types.isSubtype(type, context.runtimeException)
        && !types.isSubtype(type, context.error);
  }

  /**
   * Returns {@code list}, or an empty list if {@code list} is null.
   *
   * @param list a possibly-null list
   * @param <T> the element type of {@code list}
   * @return {@code list}, or an empty list if {@code list} is null
   */
  private static <T> List<T> nullToEmptyList(@Nullable List<T> list) {
    return list != null ? list : Collections.emptyList();
  }
}
