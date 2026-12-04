package org.checkerframework.dataflow.expression;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import javax.lang.model.element.Element;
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
    // `this.m()` invokes `m` itself.
    if (receiver instanceof SuperReference && other.receiver instanceof ThisReference thisRef) {
      return invokesMethodItselfOn(thisRef);
    }
    if (receiver instanceof ThisReference thisRef && other.receiver instanceof SuperReference) {
      return invokesMethodItselfOn(thisRef);
    }
    return false;
  }

  /**
   * Returns true if a call of this call's method, with {@code thisRef} as its receiver, invokes
   * this call's method itself rather than a method that overrides it. That holds if the method is
   * final, or if the class of {@code thisRef} is final and neither that class nor any superclass of
   * it below the method's class overrides the method.
   *
   * <p>A method's element does not determine which method a call dispatches to: a {@link
   * MethodCall} that results from viewpoint-adapting an expression written in a superclass refers
   * to the superclass's method, even if the class of {@code this} overrides it.
   *
   * @param thisRef a reference to {@code this}, such as the receiver of a call {@code this.get()}
   * @return true if a call of this call's method, with {@code thisRef} as its receiver, invokes
   *     this call's method itself
   */
  private boolean invokesMethodItselfOn(ThisReference thisRef) {
    if (ElementUtils.isFinal(method)) {
      return true;
    }
    // When the class of `this` is final, it is the run-time class of `this`.
    TypeElement thisClass = TypesUtils.getTypeElement(thisRef.getType());
    if (thisClass == null || !ElementUtils.isFinal(thisClass)) {
      return false;
    }
    Element methodClass = method.getEnclosingElement();
    for (TypeElement clazz = thisClass;
        clazz != null;
        clazz = TypesUtils.getTypeElement(clazz.getSuperclass())) {
      if (clazz.equals(methodClass)) {
        return true;
      }
      // Conservatively treat every method of the same name as an overriding method.
      for (Element member : clazz.getEnclosedElements()) {
        if (member.getKind() == ElementKind.METHOD
            && member.getSimpleName().equals(method.getSimpleName())) {
          return false;
        }
      }
    }
    // The method's class is not a superclass of the class of `this`; for example, it is an
    // interface.
    return false;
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
    if (receiver.containsModifiableAliasOf(store, other)) {
      return true;
    }
    for (JavaExpression p : arguments) {
      if (p.containsModifiableAliasOf(store, other)) {
        return true;
      }
    }
    return false; // the method call itself is not modifiable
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
