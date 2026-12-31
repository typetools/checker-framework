package org.checkerframework.dataflow.expression;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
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
   * Returns true if the called method is known to read no field or array element that a program can
   * assign. The expressions for the receiver and the arguments might nonetheless read one. For
   * example, this method returns true for {@code n.name.charAt(i)}, even though evaluating the
   * receiver reads the field {@code n.name}.
   *
   * <p>This method returns true for a method of {@code String}, of a boxed primitive type, of
   * {@code Math}, or of {@code StrictMath}, if every argument is a string, a primitive, or a boxed
   * primitive.
   *
   * @return true if the called method is known to read no assignable field or array element
   */
  private boolean methodReadsNoAssignableLocation() {
    TypeMirror type;
    if (ElementUtils.isStatic(method)) {
      TypeElement enclosingType = ElementUtils.enclosingTypeElement(method);
      if (enclosingType == null) {
        return false;
      }
      type = enclosingType.asType();
      if (TypesUtils.isDeclaredOfName(type, "java.lang.Math")
          || TypesUtils.isDeclaredOfName(type, "java.lang.StrictMath")) {
        return argumentsAreImmutable();
      }
    } else if (receiver instanceof ClassName) {
      // The receiver is a class literal, such as `String.class`, so the method is a method of
      // `Class`, not of `String`.
      return false;
    } else {
      // Use the type of the receiver rather than the class that declares the method, because the
      // method might be declared in a supertype, such as `CharSequence.charAt()`.
      type = receiver.getType();
    }
    return isStringOrPrimitiveOrBoxed(type) && argumentsAreImmutable();
  }

  /**
   * Returns true if every argument is a string, a primitive, or a boxed primitive.
   *
   * @return true if every argument is a string, a primitive, or a boxed primitive
   */
  private boolean argumentsAreImmutable() {
    return arguments.stream().allMatch(arg -> isStringOrPrimitiveOrBoxed(arg.getType()));
  }

  /**
   * Returns true if the upper bound of {@code type} is {@code String}, a primitive type, or a boxed
   * primitive type. Each of the classes is final, so every value of such a type is immutable.
   *
   * @param type a type
   * @return true if the upper bound of {@code type} is {@code String}, a primitive type, or a boxed
   *     primitive type
   */
  private static boolean isStringOrPrimitiveOrBoxed(TypeMirror type) {
    TypeMirror upperBound = TypesUtils.upperBound(type);
    return TypesUtils.isString(upperBound) || TypesUtils.isPrimitiveOrBoxed(upperBound);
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
    boolean isComparingSuperWithThis =
        (receiver instanceof SuperReference && other.receiver instanceof ThisReference)
            || (receiver instanceof ThisReference && other.receiver instanceof SuperReference);
    return method.equals(other.method)
        && (receiver.equals(other.receiver) || isComparingSuperWithThis)
        && arguments.equals(other.arguments);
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
  public boolean containsAsReceiver(AnnotationProvider provider, JavaExpression other) {
    if (syntacticEquals(other)) {
      return true;
    }
    // A method that is not side-effect-free may create the object it returns, or may fetch it from
    // state that has nothing to do with the receiver, so its result is not reached through the
    // receiver.  A side-effect-free method is assumed to return a part of its receiver, such as
    // the view that `List.subList` returns.  That assumption is unsound for a side-effect-free
    // method that returns pre-existing state that the receiver does not reach, such as a static
    // field; no annotation expresses the difference.
    if (!PurityUtils.isSideEffectFree(provider, method) && !provider.isSideEffectFree(method)) {
      return false;
    }
    return receiver.containsAsReceiver(provider, other);
  }

  @Override
  public boolean containsModifiableAliasOf(Store<?> store, JavaExpression other) {
    // The method might read any field or array element, not only those reachable from its receiver
    // and arguments.  The only local variables that it reads are its receiver and arguments.
    if (!(other instanceof LocalVariable) && !methodReadsNoAssignableLocation()) {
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
