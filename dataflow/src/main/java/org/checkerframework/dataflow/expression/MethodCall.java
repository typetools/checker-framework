package org.checkerframework.dataflow.expression;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.Store;
import org.checkerframework.dataflow.util.PurityUtils;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TypesUtils;

/** A call to a @Deterministic method. */
public class MethodCall extends JavaExpression {

  /** The method being called. */
  protected final ExecutableElement method;

  /** The receiver argument. */
  protected final JavaExpression receiver;

  /** The arguments. */
  protected final List<JavaExpression> arguments;

  /**
   * Creates a new MethodCall.
   *
   * @param type the type of the method call
   * @param method the method being called
   * @param receiver the receiver argument
   * @param arguments the arguments
   */
  public MethodCall(
      TypeMirror type,
      ExecutableElement method,
      JavaExpression receiver,
      List<JavaExpression> arguments) {
    super(type);
    this.receiver = receiver;
    this.arguments = arguments;
    this.method = method;
  }

  /**
   * Returns the ExecutableElement for the method call.
   *
   * @return the ExecutableElement for the method call
   */
  public ExecutableElement getElement() {
    return method;
  }

  /**
   * Returns true if this is a call of {@code String.length()}.
   *
   * @return true if this is a call of {@code String.length()}
   */
  public boolean isStringLength() {
    // String is final, so a method `length()` of a String receiver is String.length(), even if
    // `method` is CharSequence.length().  The receiver's type might be a type variable whose upper
    // bound is String.
    return method.getSimpleName().contentEquals("length")
        && method.getParameters().isEmpty()
        && !ElementUtils.isStatic(method)
        && TypesUtils.isString(TypesUtils.upperBound(receiver.getType()));
  }

  /**
   * Returns the method call receiver (for inspection only - do not modify).
   *
   * @return the method call receiver (for inspection only - do not modify)
   */
  public JavaExpression getReceiver() {
    return receiver;
  }

  /**
   * Returns the method call arguments (for inspection only - do not modify any of the arguments).
   *
   * @return the method call arguments (for inspection only - do not modify any of the arguments)
   */
  public List<JavaExpression> getArguments() {
    return Collections.unmodifiableList(arguments);
  }

  @SuppressWarnings("unchecked") // generic cast
  @Override
  public <T extends JavaExpression> @Nullable T containedOfClass(Class<T> clazz) {

    if (getClass() == clazz) {
      return (T) this;
    }

    T result = receiver.containedOfClass(clazz);
    if (result != null) {
      return result;
    }
    for (JavaExpression p : arguments) {
      result = p.containedOfClass(clazz);
      if (result != null) {
        return result;
      }
    }
    return null;
  }

  @Override
  public boolean isDeterministic(AnnotationProvider provider) {
    // A deterministic method returns the same value when called on the same receiver, but a
    // nondeterministic receiver expression might evaluate to a different object each time.
    return (PurityUtils.isDeterministic(provider, method) || provider.isDeterministic(method))
        && receiver.isDeterministic(provider)
        && listIsDeterministic(arguments, provider);
  }

  @Override
  public boolean isAssignableByOtherCode() {
    // TODO: The following comment is no longer accurate.  It should be removed and the
    // implementation changed.
    // There is no need to check that the method is deterministic, because a MethodCall is
    // only created for deterministic methods.
    return receiver.isModifiableByOtherCode()
        || arguments.stream().anyMatch(JavaExpression::isModifiableByOtherCode);
  }

  @Override
  public boolean isModifiableByOtherCode() {
    return isAssignableByOtherCode();
  }

  @Override
  public boolean equals(@Nullable Object obj) {
    if (this == obj) {
      return true;
    }
    if (!(obj instanceof MethodCall other)) {
      return false;
    }
    if (method.getKind() == ElementKind.CONSTRUCTOR) {
      return false;
    }
    if (!method.equals(other.method) || !arguments.equals(other.arguments)) {
      return false;
    }
    if (receiver.equals(other.receiver)) {
      return true;
    }
    // `super.m()` invokes the superclass's `m` directly, whereas `this.m()` dispatches on the
    // run-time class of the receiver, which might override `m`.  So the two calls are equal only if
    // `m` cannot be overridden.
    //
    // This test depends only on the method, not on the type of the receiver.  The type of a
    // ThisReference is unreliable:  the implicit receiver of `m()` has the type of the class that
    // declares `m`, whereas the receiver of `this.m()` has the type of the enclosing class.  Since
    // ThisReference.equals ignores the type, a test that depends on it (such as whether the class
    // of `this` is final) would make this method intransitive.
    if ((receiver instanceof SuperReference && other.receiver instanceof ThisReference)
        || (receiver instanceof ThisReference && other.receiver instanceof SuperReference)) {
      return cannotBeOverridden(method);
    }
    return false;
  }

  /**
   * Returns true if the given method cannot be overridden, so that a call of it always invokes the
   * method itself. That holds if the method is final or private.
   *
   * @param method a method
   * @return true if the method cannot be overridden
   */
  /*package-private*/ static boolean cannotBeOverridden(ExecutableElement method) {
    Set<Modifier> modifiers = method.getModifiers();
    return modifiers.contains(Modifier.FINAL) || modifiers.contains(Modifier.PRIVATE);
  }

  @Override
  public int hashCode() {
    if (method.getKind() == ElementKind.CONSTRUCTOR) {
      return System.identityHashCode(this);
    }
    return Objects.hash(method, receiver, arguments);
  }

  @Override
  public boolean syntacticEquals(JavaExpression je) {
    if (!(je instanceof MethodCall other)) {
      return false;
    }
    return method.equals(other.method)
        && this.receiver.syntacticEquals(other.receiver)
        && syntacticEqualsList(this.arguments, other.arguments);
  }

  @Override
  public boolean containsSyntacticEqualJavaExpression(JavaExpression other) {
    return syntacticEquals(other)
        || receiver.containsSyntacticEqualJavaExpression(other)
        || listContainsSyntacticEqualJavaExpression(arguments, other);
  }

  @Override
  public boolean isDefinitelyReachedThrough(
      AnnotationProvider provider, List<? extends JavaExpression> reachers) {
    if (syntacticEqualsAny(reachers)) {
      return true;
    }
    // A method that is not side-effect-free might create the object that it returns, or might fetch
    // it from state that has nothing to do with its receiver and arguments, so its result is not
    // definitely reached through them.  A side-effect-free method is assumed to return something
    // that its receiver or one of its arguments reaches, such as the view that `List.subList`
    // returns or the argument `b` that `pick(Box b)` might return.  So the result is definitely
    // reached through `reachers` if the receiver and each argument that might reach the result
    // are.  The assumption is unsound for a side-effect-free method that returns pre-existing
    // state that neither its receiver nor its arguments reach, such as a static field; no
    // annotation expresses the difference.
    if (!isSideEffectFree(provider)) {
      return false;
    }
    List<JavaExpression> argumentsThatMightReachResult = getArgumentsThatMightReachResult();
    for (JavaExpression argument : argumentsThatMightReachResult) {
      if (!argument.isDefinitelyReachedThrough(provider, reachers)) {
        return false;
      }
    }
    if (ElementUtils.isStatic(method)) {
      // The receiver of a static method is a class name, which reaches no object, so only the
      // arguments can reach the result.  If no argument might reach the result, then the result is
      // not reached through anything that the call uses:  it is a fresh object or pre-existing
      // state that is reachable only through static fields, as for `@Pure static Box getGlobal() {
      // return global; }` or a singleton that `getInstance()` returns.  Such a result is not
      // definitely reached through `reachers`.
      return !argumentsThatMightReachResult.isEmpty();
    }
    return receiver.isDefinitelyReachedThrough(provider, reachers);
  }

  /**
   * Returns true if the method that this calls is side-effect-free, according to its purity
   * annotations or to {@code provider}.
   *
   * @param provider an annotation provider, which can deem a method side-effect-free even without a
   *     purity annotation
   * @return true if the method that this calls is side-effect-free
   */
  public boolean isSideEffectFree(AnnotationProvider provider) {
    return PurityUtils.isSideEffectFree(provider, method) || provider.isSideEffectFree(method);
  }

  /**
   * Returns each expression among the arguments of this call that might {@linkplain JavaExpression
   * reach} the object that the call returns, if the method is side-effect-free. A side-effect-free
   * method might return an object that an argument {@linkplain JavaExpression reaches}, such as the
   * argument itself.
   *
   * <p>The result omits an expression that {@linkplain JavaExpression reaches} no mutable object,
   * as {@link #reachesNoMutableObject} determines, such as an expression of type {@code String} or
   * a class literal. For an array that the call site creates, such as the array that holds the
   * arguments to a varargs formal parameter, the result contains the array's initializers rather
   * than the array: modifying the array itself is not visible outside the call site. For example,
   * for {@code m(b, 1, null, "s", new Box[] {c})}, the result is {@code [b, c]}.
   *
   * @return each expression among the arguments of this call that might {@linkplain JavaExpression
   *     reach} the object that the call returns
   */
  public List<JavaExpression> getArgumentsThatMightReachResult() {
    List<JavaExpression> result = new ArrayList<>();
    addExpressionsThatMightReachResult(arguments, result);
    return result;
  }

  /**
   * Adds to {@code result} each expression among {@code expressions} that might {@linkplain
   * JavaExpression reach} a mutable object, as {@link #getArgumentsThatMightReachResult} describes.
   *
   * @param expressions arguments of a method call, or initializers of an array that a method call's
   *     arguments contain
   * @param result the list to which to add
   */
  private static void addExpressionsThatMightReachResult(
      List<JavaExpression> expressions, List<JavaExpression> result) {
    for (JavaExpression expression : expressions) {
      if (expression instanceof ArrayCreation arrayCreation) {
        addExpressionsThatMightReachResult(arrayCreation.getInitializers(), result);
      } else if (!reachesNoMutableObject(expression)) {
        result.add(expression);
      }
    }
  }

  /**
   * Returns true if {@code expression} {@linkplain JavaExpression reaches} no mutable object: the
   * expression's type is one that {@link #typeReachesNoMutableObject} accepts; or the expression is
   * the literal {@code null}, possibly cast to a reference type, or a class literal, such as {@code
   * Foo.class}.
   *
   * <p>A static field, such as an enum constant, might reach a mutable object, so this method
   * returns false for it.
   *
   * <p>This method does not use {@link TypesUtils#isImmutableTypeInJdk}: some of the types that it
   * accepts are only shallowly immutable, or have mutable subtypes.
   *
   * @param expression an expression
   * @return true if {@code expression} {@linkplain JavaExpression reaches} no mutable object
   */
  private static boolean reachesNoMutableObject(JavaExpression expression) {
    return typeReachesNoMutableObject(expression.getType())
        || (expression instanceof ValueLiteral literal && literal.getValue() == null)
        || expression instanceof ClassName;
  }

  /**
   * Returns true if every value of {@code type} {@linkplain JavaExpression reaches} no mutable
   * object: {@code type} is a primitive type, a boxed primitive type, or {@code String}; or a type
   * variable or wildcard whose upper bound is such a type; or an intersection type, one of whose
   * bounds is such a type. Each boxed primitive type and {@code String} is final, so a value of an
   * intersection type that has one of them as a bound is an instance of that type.
   *
   * @param type a type
   * @return true if every value of {@code type} {@linkplain JavaExpression reaches} no mutable
   *     object
   */
  public static boolean typeReachesNoMutableObject(TypeMirror type) {
    type = TypesUtils.upperBound(type);
    if (type instanceof IntersectionType intersectionType) {
      for (TypeMirror bound : intersectionType.getBounds()) {
        if (typeReachesNoMutableObject(bound)) {
          return true;
        }
      }
      return false;
    }
    return TypesUtils.isPrimitiveOrBoxed(type) || TypesUtils.isString(type);
  }

  @Override
  public boolean containsModifiableAliasOf(Store<?> store, JavaExpression other) {
    // The method might read any field or array element, not only those reachable from its receiver
    // and arguments.  The only local variables that it reads are its receiver and arguments.
    // `String.length()` reads no assignable location other than those that its receiver reads,
    // because a string is immutable.
    if (!(other instanceof LocalVariable) && !isStringLength()) {
      return true;
    }
    return receiver.containsModifiableAliasOf(store, other)
        || listContainsModifiableAliasOf(arguments, store, other);
  }

  @Override
  public String toString() {
    StringBuilder preParen = new StringBuilder();
    if (receiver instanceof ClassName className && ElementUtils.isStatic(method)) {
      // The receiver of a static method prints as a type name.  The receiver of an instance method
      // that is a ClassName is a class literal, such as `Foo.class`.
      preParen.append(className.getTypeString());
    } else {
      preParen.append(receiver.toStringAsPostfixOperand());
    }
    preParen.append('.');
    String methodName = method.getSimpleName().toString();
    preParen.append(methodName);
    preParen.append('(');
    StringJoiner result = new StringJoiner(", ", preParen, ")");
    for (JavaExpression argument : arguments) {
      result.add(argument.toString());
    }
    return result.toString();
  }

  @Override
  public <R, P> R accept(JavaExpressionVisitor<R, P> visitor, P p) {
    return visitor.visitMethodCall(this, p);
  }
}
