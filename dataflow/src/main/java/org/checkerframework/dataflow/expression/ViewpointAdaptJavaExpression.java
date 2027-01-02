package org.checkerframework.dataflow.expression;

import java.util.List;
import org.checkerframework.checker.nullness.qual.EnsuresNonNullIf;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;

/**
 * This class has methods to viewpoint-adapt {@link JavaExpression} by replacing {@link
 * ThisReference} and {@link FormalParameter} expressions with the given {@link JavaExpression}s.
 * When it replaces {@link ThisReference} by an expression other than {@code this} or {@code super},
 * it also replaces {@link SuperReference}, and it replaces a call on {@code super} of an
 * overridable method by {@link Unknown}.
 */
public final class ViewpointAdaptJavaExpression extends JavaExpressionConverter {

  // Public static methods

  /**
   * Replaces {@link FormalParameter}s by {@code args} in {@code javaExpr}. ({@link ThisReference}s
   * are not converted.)
   *
   * @param javaExpr the expression to viewpoint-adapt
   * @param args the expressions that replace {@link FormalParameter}s; if null, {@link
   *     FormalParameter}s are not replaced
   * @return the viewpoint-adapted expression
   */
  public static JavaExpression viewpointAdapt(
      JavaExpression javaExpr, @Nullable List<JavaExpression> args) {
    return viewpointAdapt(javaExpr, null, args);
  }

  /**
   * Replaces {@link ThisReference} with {@code thisReference} in {@code javaExpr}. ({@link
   * FormalParameter}s are not replaced.)
   *
   * @param javaExpr the expression to viewpoint-adapt
   * @param thisReference the expression that replaces occurrences of {@link ThisReference}; if
   *     null, {@link ThisReference}s are not replaced
   * @return the viewpoint-adapted expression
   */
  public static JavaExpression viewpointAdapt(
      JavaExpression javaExpr, @Nullable JavaExpression thisReference) {
    return viewpointAdapt(javaExpr, thisReference, null);
  }

  /**
   * Replaces {@link FormalParameter}s with {@code args} and {@link ThisReference} with {@code
   * thisReference} in {@code javaExpr}.
   *
   * @param javaExpr the expression to viewpoint-adapt
   * @param thisReference the expression that replaces occurrences of {@link ThisReference}; if
   *     null, {@link ThisReference}s are not replaced
   * @param args the expressions that replace {@link FormalParameter}s; if null, {@link
   *     FormalParameter}s are not replaced
   * @return the viewpoint-adapted expression
   */
  public static JavaExpression viewpointAdapt(
      JavaExpression javaExpr,
      @Nullable JavaExpression thisReference,
      @Nullable List<JavaExpression> args) {
    return new ViewpointAdaptJavaExpression(thisReference, args, true).convert(javaExpr);
  }

  /**
   * Viewpoint-adapts {@code javaExpr} to a constructor invocation. Replaces {@link
   * FormalParameter}s with {@code args} and {@link ThisReference} with {@code receiver}, but never
   * replaces {@link SuperReference}.
   *
   * <p>The receiver of a constructor invocation {@code outer.new Inner()} is the enclosing instance
   * {@code outer}, not the object under construction, so {@code super} in a contract of the
   * constructor does not denote {@code outer}.
   *
   * @param javaExpr the expression to viewpoint-adapt
   * @param receiver the receiver of the constructor invocation, which replaces occurrences of
   *     {@link ThisReference}; if null, {@link ThisReference}s are not replaced
   * @param args the expressions that replace {@link FormalParameter}s; if null, {@link
   *     FormalParameter}s are not replaced
   * @return the viewpoint-adapted expression
   */
  static JavaExpression viewpointAdaptToConstructorInvocation(
      JavaExpression javaExpr,
      @Nullable JavaExpression receiver,
      @Nullable List<JavaExpression> args) {
    return new ViewpointAdaptJavaExpression(receiver, args, false).convert(javaExpr);
  }

  // Fields

  /** List of arguments used to replace occurrences of {@link FormalParameter}s. */
  private final @Nullable List<JavaExpression> args;

  /** The expression to replace occurrences of {@link ThisReference}. */
  private final @Nullable JavaExpression thisReference;

  /**
   * True if {@link SuperReference} may be replaced by {@link #thisReference}; see {@link
   * #replacesSuper}.
   */
  private final boolean mayReplaceSuper;

  // Instance methods

  /**
   * Creates a {@link JavaExpressionConverter} that viewpoint-adapts using the given {@code
   * thisReference} and {@code args}.
   *
   * @param thisReference the expression that replaces occurrences of {@link ThisReference}; {@code
   *     null} means don't replace
   * @param args list of arguments that replace occurrences of {@link FormalParameter}s; {@code
   *     null} means don't replace
   * @param mayReplaceSuper true if {@link SuperReference} may be replaced by {@code thisReference};
   *     false if {@link SuperReference} is never replaced
   */
  private ViewpointAdaptJavaExpression(
      @Nullable JavaExpression thisReference,
      @Nullable List<JavaExpression> args,
      boolean mayReplaceSuper) {
    this.args = args;
    this.thisReference = thisReference;
    this.mayReplaceSuper = mayReplaceSuper;
  }

  @Override
  protected JavaExpression visitThisReference(ThisReference thisExpr, Void unused) {
    if (thisReference != null) {
      return thisReference;
    }
    return super.visitThisReference(thisExpr, unused);
  }

  /**
   * {@inheritDoc}
   *
   * <p>{@code super} denotes the same object as {@code this}, so it is replaced by the expression
   * that replaces {@code this}, unless that expression is itself {@code this} or {@code super}, in
   * which case {@code super} already denotes that object. For example, at a call {@code
   * other.n(k)}, a parameter type {@code @KeyFor("super")} becomes {@code @KeyFor("other")}.
   * Otherwise, a key for the caller's map could be passed where a key for {@code other}'s map is
   * required.
   */
  @Override
  protected JavaExpression visitSuperReference(SuperReference superExpr, Void unused) {
    if (replacesSuper()) {
      return thisReference;
    }
    return super.visitSuperReference(superExpr, unused);
  }

  /**
   * {@inheritDoc}
   *
   * <p>If {@code super} is replaced, then a call {@code super.m()} becomes {@link Unknown}, unless
   * {@code m} is final or private. No expression at the call site denotes its value: a call on the
   * expression that replaces {@code this} dispatches on the run-time class of its receiver rather
   * than invoking the superclass's {@code m} directly, and {@code super.m()} at the call site is a
   * call on a different object.
   */
  @Override
  protected JavaExpression visitMethodCall(MethodCall methodCallExpr, Void unused) {
    if (replacesSuper()
        && methodCallExpr.getReceiver() instanceof SuperReference
        && !MethodCall.cannotBeOverridden(methodCallExpr.getElement())) {
      MethodCall superCall =
          new MethodCall(
              methodCallExpr.getType(),
              methodCallExpr.getElement(),
              methodCallExpr.getReceiver(),
              convert(methodCallExpr.getArguments()));
      // The string is not a Java expression, so it differs from that of every expression that a
      // programmer can write.
      return new Unknown(
          methodCallExpr.getType(), "(" + superCall + " on object " + thisReference + ")");
    }
    return super.visitMethodCall(methodCallExpr, unused);
  }

  /**
   * Returns true if this converter replaces {@code super} by {@link #thisReference}.
   *
   * @return true if this converter replaces {@code super} by {@link #thisReference}
   */
  @EnsuresNonNullIf(expression = "thisReference", result = true)
  @Pure
  private boolean replacesSuper() {
    return mayReplaceSuper
        && thisReference != null
        && !(thisReference instanceof ThisReference)
        && !(thisReference instanceof SuperReference);
  }

  @Override
  protected JavaExpression visitFormalParameter(FormalParameter parameterExpr, Void unused) {
    if (args != null) {
      int index = parameterExpr.getIndex() - 1;
      if (index < args.size()) {
        return args.get(index);
      }
    }
    return super.visitFormalParameter(parameterExpr, unused);
  }
}
