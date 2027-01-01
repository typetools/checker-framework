package org.checkerframework.dataflow.expression;

import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.UnaryOperator;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.Name;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import org.checkerframework.checker.interning.qual.EqualsMethod;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.Store;
import org.checkerframework.dataflow.cfg.node.ArrayAccessNode;
import org.checkerframework.dataflow.cfg.node.ArrayCreationNode;
import org.checkerframework.dataflow.cfg.node.BinaryOperationNode;
import org.checkerframework.dataflow.cfg.node.ClassNameNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.NarrowingConversionNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NullLiteralNode;
import org.checkerframework.dataflow.cfg.node.StringConversionNode;
import org.checkerframework.dataflow.cfg.node.SuperNode;
import org.checkerframework.dataflow.cfg.node.ThisNode;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
import org.checkerframework.dataflow.cfg.node.UnaryOperationNode;
import org.checkerframework.dataflow.cfg.node.ValueLiteralNode;
import org.checkerframework.dataflow.cfg.node.WideningConversionNode;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

// The Lock Checker also supports "<self>" as a JavaExpression, but that is implemented in the Lock
// Checker.
// There are no special subclasses (AST nodes) for "<self>".
/**
 * This class represents a Java expression and its type. It does not represent all possible Java
 * expressions. For example, it does not represent a ternary conditional expression {@code ?:},
 * because there is no CFG node for that expression (the expression is turned into multiple CFG
 * nodes). Use {@link org.checkerframework.dataflow.expression.Unknown} for unrepresentable
 * expressions.
 *
 * <p>This class's representation is like an AST: subparts are also expressions. For declared names
 * (fields, local variables, and methods), it also contains an Element.
 *
 * <p>Each subclass represents a different type of expression, such as {@link
 * org.checkerframework.dataflow.expression.MethodCall}, {@link
 * org.checkerframework.dataflow.expression.ArrayAccess}, {@link
 * org.checkerframework.dataflow.expression.LocalVariable}, etc.
 *
 * <p>The documentation of this package uses the term <em>reach</em>. An object reaches itself and
 * each object that a field or an array element of an object that it reaches refers to. For example,
 * if {@code a.f} refers to {@code b} and {@code b.g} refers to {@code c}, then {@code a} reaches
 * {@code a}, {@code b}, and {@code c}. A static field is not part of any object, so no object
 * reaches an object through a static field. An expression reaches what its value reaches: in a
 * given execution, the expression {@code a.f} reaches {@code b} and {@code c}. An expression
 * reaches another expression if it reaches the value of that expression. An expression whose value
 * is {@code null} or a primitive value reaches no object. An expression <em>might reach</em> an
 * object if its value reaches the object in some execution.
 *
 * @see <a href="https://checkerframework.org/manual/#java-expressions-as-arguments">the syntax of
 *     Java expressions supported by the Checker Framework</a>
 */
public abstract class JavaExpression {
  /** The type of this expression. */
  protected final TypeMirror type;

  /**
   * Creates a JavaExpression.
   *
   * @param type the type of the expression
   */
  protected JavaExpression(TypeMirror type) {
    assert type != null;
    this.type = type;
  }

  public TypeMirror getType() {
    return type;
  }

  /**
   * Returns true if the expression is deterministic.
   *
   * @param provider an annotation provider (a type factory)
   * @return true if this expression is deterministic
   */
  @Pure
  public abstract boolean isDeterministic(AnnotationProvider provider);

  /**
   * Returns true if all the expressions in the list are deterministic.
   *
   * @param list the list whose elements to test
   * @param provider an annotation provider (a type factory)
   * @return true if all the expressions in the list are deterministic
   */
  @Pure
  public static boolean listIsDeterministic(
      List<? extends @Nullable JavaExpression> list, AnnotationProvider provider) {
    return list.stream().allMatch(je -> je == null || je.isDeterministic(provider));
  }

  /**
   * Returns true if some subexpression of this can be assigned to from outside the current method
   * body.
   *
   * <p>This is false for local variables, the self reference, final field accesses whose receiver
   * is not {@link #isAssignableByOtherCode}, and operations whose operands are all not {@link
   * #isModifiableByOtherCode}.
   *
   * @return true if some subexpression of this can be assigned to from outside the current method
   *     body
   * @see #isModifiableByOtherCode
   */
  @Pure
  public abstract boolean isAssignableByOtherCode();

  /**
   * Returns true if the abstract value of this expression can be changed by a method call;
   * equivalently, if the abstract value can be changed by a side effect from outside the containing
   * method.
   *
   * <p>Approximately, this returns true if the expression is {@link #isAssignableByOtherCode} or
   * its type is mutable. ({@code String} is an immutable type.)
   *
   * @return true if the value of this expression can be changed from outside the current method
   *     body
   * @see #isAssignableByOtherCode
   */
  @Pure
  public abstract boolean isModifiableByOtherCode();

  //
  // Equality and containment
  //

  /**
   * Returns true if and only if the two Java expressions are syntactically identical.
   *
   * <p>This is a stricter test than {@link #equals}, which accommodates commutativity of
   * operations.
   *
   * @param je the other Java expression to compare to this one
   * @return true if and only if the two Java expressions are syntactically identical
   */
  @EqualsMethod
  @Pure
  public abstract boolean syntacticEquals(JavaExpression je);

  /**
   * Returns true if the corresponding list elements satisfy {@link #syntacticEquals}.
   *
   * @param lst1 the first list to compare
   * @param lst2 the second list to compare
   * @return true if the corresponding list elements satisfy {@link #syntacticEquals}
   */
  @SuppressWarnings("RedundantControlFlow")
  @Pure
  public static boolean syntacticEqualsList(
      List<? extends @Nullable JavaExpression> lst1,
      List<? extends @Nullable JavaExpression> lst2) {
    if (lst1.size() != lst2.size()) {
      return false;
    }
    for (int i = 0; i < lst1.size(); i++) {
      JavaExpression dim1 = lst1.get(i);
      JavaExpression dim2 = lst2.get(i);
      if (dim1 == null && dim2 == null) {
        continue;
      } else if (dim1 == null || dim2 == null) {
        return false;
      } else {
        if (!dim1.syntacticEquals(dim2)) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * Returns true if and only if this contains a JavaExpression that is syntactically equal to
   * {@code other}.
   *
   * @param other the JavaExpression to search for
   * @return true if and only if this contains a JavaExpression that is syntactically equal to
   *     {@code other}
   */
  @Pure
  public abstract boolean containsSyntacticEqualJavaExpression(JavaExpression other);

  /**
   * Returns true if the given list contains a JavaExpression that is syntactically equal to {@code
   * other}.
   *
   * @param list the list in which to search for a match
   * @param other the JavaExpression to search for
   * @return true if and only if the list contains a JavaExpression that is syntactically equal to
   *     {@code other}
   */
  @Pure
  public static boolean listContainsSyntacticEqualJavaExpression(
      List<? extends @Nullable JavaExpression> list, JavaExpression other) {
    return list.stream()
        .anyMatch(je -> je != null && je.containsSyntacticEqualJavaExpression(other));
  }

  /**
   * Returns true if some element of the list {@link #containsModifiableAliasOf contains a
   * modifiable alias of} {@code other}.
   *
   * @param list a list of expressions, each of which might be {@code null}
   * @param store the store, which determines whether two expressions might alias
   * @param other a local variable, field access, or array access that is assigned
   * @return true if assigning {@code other} might change the value of some element of {@code list}
   */
  public static boolean listContainsModifiableAliasOf(
      List<? extends @Nullable JavaExpression> list, Store<?> store, JavaExpression other) {
    return list.stream().anyMatch(je -> je != null && je.containsModifiableAliasOf(store, other));
  }

  /**
   * Returns true if this is definitely reached through {@code receiver}. For example, {@code a.f.g}
   * is definitely reached through {@code a.f} and through {@code a}.
   *
   * <p>This method is equivalent to {@link #isDefinitelyReachedThrough} with a one-element list;
   * the documentation of that method defines "definitely reached through".
   *
   * @param provider how to get annotations
   * @param receiver an expression through which to test whether this is definitely reached
   * @return true if this is definitely reached through {@code receiver}
   * @deprecated use {@link #isDefinitelyReachedThrough}
   */
  @Deprecated // 2026-12-10
  @Pure
  public final boolean containsAsReceiver(AnnotationProvider provider, JavaExpression receiver) {
    return isDefinitelyReachedThrough(provider, Collections.singletonList(receiver));
  }

  /**
   * Returns true if this is definitely reached through the expressions in {@code reachers}: one of
   * {@code reachers} {@linkplain JavaExpression reaches} each object that this might evaluate to,
   * other than a fresh object. For example, {@code a.f.g} is definitely reached through {@code
   * [a.f]}, through {@code [a]}, and through {@code [a, b]}. A false result does not mean that this
   * is outside what {@code reachers} {@linkplain JavaExpression reach}; it means only that this
   * method cannot show that this is inside it.
   *
   * <p>This method returns true if this is syntactically equal to one of {@code reachers} or, for
   * an access of an instance field or an array access, if the receiver of this is definitely
   * reached through {@code reachers}, recursively. The relation is reflexive and transitive, but
   * <b>not symmetric</b>: {@code a.f} is definitely reached through {@code [a]}, but {@code a} is
   * not definitely reached through {@code [a.f]}. Callers must therefore pass the arguments in the
   * intended order, and must not rely on it as an equivalence relation.
   *
   * <p>A {@link MethodCall} whose method is not side-effect-free is definitely reached only through
   * a list that contains an expression syntactically equal to the call: {@code a.m()} might
   * evaluate to an object that has nothing to do with {@code a}. A {@link MethodCall} to a
   * side-effect-free method is definitely reached through {@code reachers} if its receiver (unless
   * the method is static) and each argument that {@link
   * MethodCall#getArgumentsThatMightReachResult} returns are definitely reached through them. A
   * call to a static method is definitely reached through {@code reachers} only if some argument
   * might reach its result: a call such as {@code getInstance()} might return a static field.
   * Different elements of {@code reachers} can cover different parts of the call: {@code a.get(b)}
   * is definitely reached through {@code [a, b]}, but neither through {@code [a]} nor through
   * {@code [b]}. This rule assumes that a side-effect-free method returns a fresh object or an
   * object that its receiver or one of its arguments {@linkplain JavaExpression reaches}; the
   * assumption is false for a side-effect-free method that returns the value of a static field.
   *
   * @param provider how to get annotations
   * @param reachers a list of expressions through which to test whether this is definitely reached
   * @return true if this is definitely reached through the expressions in {@code reachers}
   */
  @Pure
  public boolean isDefinitelyReachedThrough(
      AnnotationProvider provider, List<? extends JavaExpression> reachers) {
    return syntacticEqualsAny(reachers);
  }

  /**
   * Returns true if this is syntactically equal to some element of {@code list}.
   *
   * @param list a list of expressions to compare to
   * @return true if this is syntactically equal to some element of {@code list}
   */
  @Pure
  protected boolean syntacticEqualsAny(List<? extends JavaExpression> list) {
    for (JavaExpression je : list) {
      if (syntacticEquals(je)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the given expression with each use of {@code super} replaced by {@code this}, except
   * where the replacement would change what the expression denotes. {@code super} and {@code this}
   * denote the same object, and a {@link FieldAccess} stores the field that it refers to, so {@code
   * super.f} and {@code this.f} denote the same location. But {@code super.m()} invokes the
   * superclass's {@code m} directly, whereas {@code this.m()} dispatches on the run-time class of
   * the receiver, which might override {@code m}. So this method does not replace the receiver
   * {@code super} of a call {@code super.m()}, unless {@code m} is final or private. The result
   * denotes exactly what the argument does. ({@link SuperReference#isDefinitelyReachedThrough}
   * treats {@code super} as definitely reached through {@code this}, so {@code this} still covers
   * {@code super.m()}.)
   *
   * <p>Rewriting makes an expression that is written in terms of {@code super} comparable, by
   * {@link #syntacticEquals}, to the same expression written in terms of {@code this}.
   *
   * @param expr an expression
   * @return the expression, with each use of {@code super} that is not the receiver of an
   *     overridable method's call replaced by {@code this}
   * @see #superToThisIncludingOverridableCalls
   */
  @SideEffectFree
  public static JavaExpression superToThis(JavaExpression expr) {
    return superToThis(expr, false);
  }

  /**
   * Returns the given expression with every use of {@code super} replaced by {@code this}. A {@code
   * super} that is qualified by a class, such as {@code Outer.super}, might denote an enclosing
   * instance, so it is not a {@link SuperReference}, and this method does not replace it; by
   * contrast, {@code I.super} for an interface {@code I} is a {@link SuperReference}. Unlike {@link
   * #superToThis}, this method also replaces the receiver of a call {@code super.m()} that might
   * invoke a different method than {@code this.m()} does. So the result does not necessarily denote
   * what the argument does: it conflates {@code super.m()} with {@code this.m()}.
   *
   * <p>A client that over-approximates the expressions that a call might change, such as the
   * expressions that a {@code @SideEffectsOnly} annotation permits a callee to modify, can rewrite
   * both those expressions and the expressions that it compares them against. Then a change to
   * either of {@code super.m()} and {@code this.m()}, which return the same object unless a
   * subclass overrides {@code m}, matches both.
   *
   * @param expr an expression
   * @return the expression, with every {@link SuperReference} replaced by {@code this}
   */
  @SideEffectFree
  public static JavaExpression superToThisIncludingOverridableCalls(JavaExpression expr) {
    return superToThis(expr, true);
  }

  /**
   * Returns the given expression with uses of {@code super} replaced by {@code this}.
   *
   * @param expr an expression
   * @param rewriteOverridableCalls true if the receiver {@code super} of a call {@code super.m()}
   *     should be replaced even if {@code this.m()} might invoke a method that overrides {@code m}
   * @return the expression, with uses of {@code super} replaced by {@code this}
   */
  @SideEffectFree
  private static JavaExpression superToThis(JavaExpression expr, boolean rewriteOverridableCalls) {
    if (!expr.containsOfClass(SuperReference.class)) {
      return expr;
    }
    JavaExpressionConverter converter =
        new JavaExpressionConverter() {
          @Override
          protected JavaExpression visitMethodCall(MethodCall methodCallExpr, Void unused) {
            if (!rewriteOverridableCalls
                && methodCallExpr.getReceiver() instanceof SuperReference superRef
                && !MethodCall.cannotBeOverridden(methodCallExpr.getElement())) {
              List<JavaExpression> args = convert(methodCallExpr.getArguments());
              return new MethodCall(
                  methodCallExpr.getType(), methodCallExpr.getElement(), superRef, args);
            }
            return super.visitMethodCall(methodCallExpr, unused);
          }

          @Override
          protected JavaExpression visitSuperReference(SuperReference superExpr, Void unused) {
            return new ThisReference(superExpr.getType());
          }
        };
    return converter.convert(expr);
  }

  /**
   * Returns the given expression with the receiver of every access to a static field replaced by
   * the class that declares the field.
   *
   * <p>A static field can be written in several ways, such as {@code global}, {@code Node.global},
   * and {@code p.global}, all of which denote the same location. In the results for these
   * expressions, the field accesses are {@linkplain #syntacticEquals syntactically equal}, and the
   * result for {@code p.global} does not contain {@code p}.
   *
   * @param expr an expression
   * @param types the type utilities
   * @return the expression, with every static field access written in terms of its declaring class
   */
  @SideEffectFree
  public static JavaExpression qualifyStaticFieldsByDeclaringClass(
      JavaExpression expr, Types types) {
    if (!expr.containsOfClass(FieldAccess.class)) {
      return expr;
    }
    JavaExpressionConverter converter =
        new JavaExpressionConverter() {
          @Override
          protected JavaExpression visitFieldAccess(FieldAccess fieldAccessExpr, Void unused) {
            if (!fieldAccessExpr.isStatic()) {
              return super.visitFieldAccess(fieldAccessExpr, unused);
            }
            VariableElement field = fieldAccessExpr.getField();
            TypeElement declaringClass = ElementUtils.enclosingTypeElement(field);
            if (declaringClass == null) {
              return fieldAccessExpr;
            }
            return new FieldAccess(
                new ClassName(types.erasure(declaringClass.asType())),
                fieldAccessExpr.getType(),
                field);
          }
        };
    return converter.convert(expr);
  }

  /**
   * Returns {@code atDeclaration} rewritten so that it can be viewpoint-adapted to a call of {@code
   * method}, or null if no rewriting allows that. This method does not perform the viewpoint
   * adaptation: the result is still in the scope of {@code method}, and the caller viewpoint-adapts
   * it, as by {@link #atMethodInvocation}. After viewpoint adaptation, the result is comparable
   * with the caller's own expressions after {@link #superToThis} rewrites them.
   *
   * <p>This method first rewrites the expression by {@link #superToThis}, so that viewpoint
   * adaptation adapts a field access through the method's {@code super}, such as {@code super.f},
   * along with the method's {@code this}. Viewpoint adaptation replaces {@code this} but not {@code
   * super}.
   *
   * <p>At that point, each remaining occurrence of {@code super} is the receiver of a call such as
   * {@code super.m()} of an overridable method {@code m}, which invokes the method's superclass's
   * {@code m} directly.
   *
   * <ul>
   *   <li>If {@code receiverIsCallersOwn} is true -- that is, the receiver is the caller's own
   *       {@code this} or {@code super}, not that of a class that encloses the caller's class; see
   *       {@link #isCallersOwnReceiver} -- then the method's {@code super} is the caller's {@code
   *       super}, and the result is the rewritten expression. A {@link MethodCall} records the
   *       method that it invokes, so the result's {@code super.m()} equals the caller's {@code
   *       super.m()} only if the two invoke the same method.
   *   <li>Otherwise, no expression at the call site denotes the result of {@code super.m()}. If
   *       {@code receiver} is non-null and the expression is reached through the method's {@code
   *       this} or {@code super}, as {@link #isDefinitelyReachedThrough} defines it, then the
   *       result is the method's {@code this}, which viewpoint adaptation turns into {@code
   *       receiver}. This over-approximates: the result stands for everything that is reached
   *       through the receiver, under the assumption of {@link #isDefinitelyReachedThrough} that a
   *       side-effect-free method returns part of its receiver. Otherwise, the result is null.
   *       <p>A side-effect-free method might instead return an argument: if {@code pick(Box b)}
   *       returns {@code b}, then {@code super.pick(#1)} is the argument, which the receiver need
   *       not reach. Over-approximating by the receiver would omit the argument, whereas the
   *       viewpoint adaptation {@code receiver.pick(p)} of {@code this.pick(#1)} retains {@code p},
   *       so the caller can tell that what {@code p} reaches might be side-effected. {@link
   *       MethodCall#isDefinitelyReachedThrough} accounts for this: a call on the way from the
   *       expression to the method's {@code this} must have no argument that is neither of an
   *       immutable type nor itself reached through the method's {@code this}.
   *       <p>The assumption remains unsound for a side-effect-free method that returns state that
   *       neither its receiver nor its arguments reach, such as a static field; no annotation
   *       states which state a side-effect-free method returns. A caller can compensate by also
   *       treating the call itself, with its receiver {@code super} rewritten as {@code this}, as
   *       side-effected, as {@code CFAbstractAnalysis} does.
   * </ul>
   *
   * <p>Because the over-approximating result is the method's {@code this}, a caller that treats
   * some receivers as unobservable -- for example, an object that the caller just allocated --
   * passes null as {@code receiver} for such a receiver. What the receiver reaches might have
   * existed before the call, even though the receiver itself did not.
   *
   * @param atDeclaration an expression written in an annotation of {@code method}
   * @param method a method, in whose scope {@code atDeclaration} was parsed
   * @param receiver the receiver at a call site of {@code method}, or null if there is none or if
   *     the caller cannot use it to stand for everything that it reaches
   * @param receiverIsCallersOwn true if the receiver at the call site is the {@code this} or {@code
   *     super} of the innermost class that encloses the call site, as {@link #isCallersOwnReceiver}
   *     determines
   * @param provider the annotation provider
   * @return the rewritten expression, still in the scope of {@code method}, or null if it cannot be
   *     viewpoint-adapted to the call site
   */
  public static @Nullable JavaExpression superToThisForCallSite(
      JavaExpression atDeclaration,
      ExecutableElement method,
      @Nullable JavaExpression receiver,
      boolean receiverIsCallersOwn,
      AnnotationProvider provider) {
    JavaExpression result = superToThis(atDeclaration);
    if (!result.containsOfClass(SuperReference.class) || receiverIsCallersOwn) {
      return result;
    }
    if (receiver != null) {
      @SuppressWarnings("nullness:dereference.of.nullable") // a method has an enclosing class
      TypeMirror methodClass = ElementUtils.enclosingTypeElement(method).asType();
      ThisReference methodThis = new ThisReference(methodClass);
      // `SuperReference.isDefinitelyReachedThrough` treats `super` as definitely reached through
      // `this`, so this test succeeds for an expression reached through `super` as well as through
      // `this`.
      if (result.isDefinitelyReachedThrough(provider, Collections.singletonList(methodThis))) {
        return methodThis;
      }
    }
    return null;
  }

  /**
   * Returns true if the receiver of {@code invocation} is the {@code this} or {@code super} of
   * {@code callerClass}, rather than the {@code this} of a class that encloses {@code callerClass}.
   *
   * <p>The test is lexical, because the type of the receiver does not suffice: if an inner class
   * {@code Inner} extends its enclosing class {@code Outer}, then {@code Outer.this} has a
   * supertype of {@code Inner} but is a different object than {@code Inner}'s {@code this}.
   *
   * @param invocation a method invocation
   * @param callerClass the innermost class that encloses {@code invocation}, or null if it is
   *     unknown
   * @param types the type utilities
   * @return true if the receiver of {@code invocation} is the {@code this} or {@code super} of
   *     {@code callerClass}
   */
  public static boolean isCallersOwnReceiver(
      MethodInvocationTree invocation, @Nullable TypeMirror callerClass, Types types) {
    if (callerClass == null) {
      return false;
    }
    ExecutableElement method = TreeUtils.elementFromUse(invocation);
    if (ElementUtils.isStatic(method)) {
      return false;
    }
    if (TreeUtils.isSuperConstructorCall(invocation)
        || TreeUtils.isThisConstructorCall(invocation)) {
      // The receiver is the object under construction, even for a qualified superclass constructor
      // invocation `outer.super(...)`, whose qualifier is the enclosing instance of that object.
      return true;
    }
    ExpressionTree receiverTree = TreeUtils.getReceiverTree(invocation);
    if (receiverTree == null) {
      // The receiver is implicit.  It is the `this` of the innermost enclosing class of which the
      // method is a member (JLS 15.12.1).
      TypeElement methodClass = ElementUtils.enclosingTypeElement(method);
      if (methodClass == null) {
        return false;
      }
      return isMemberOf(method, methodClass, callerClass, types);
    }
    return isCallersOwnThisOrSuper(receiverTree, callerClass, types);
  }

  /**
   * Returns true if {@code method}, which {@code methodClass} declares, is a member of {@code
   * clazz}: that is, if {@code clazz} is {@code methodClass} or inherits {@code method} from it
   * (JLS 8.2, 8.4.8). This does not account for overriding or hiding, which do not matter for
   * determining which enclosing instance is the receiver of a method invocation that has no
   * explicit receiver.
   *
   * @param method a non-static method
   * @param methodClass the class or interface that declares {@code method}
   * @param clazz a class or interface
   * @param types the type utilities
   * @return true if {@code method} is a member of {@code clazz}
   */
  private static boolean isMemberOf(
      ExecutableElement method, TypeElement methodClass, TypeMirror clazz, Types types) {
    TypeMirror methodClassType = methodClass.asType();
    Set<Modifier> modifiers = method.getModifiers();
    if (modifiers.contains(Modifier.PRIVATE)) {
      // A private method is not inherited, so it is a member only of the class that declares it.
      return types.isSameType(types.erasure(clazz), types.erasure(methodClassType));
    }
    if (!TypesUtils.isErasedSubtype(clazz, methodClassType, types)) {
      return false;
    }
    if (modifiers.contains(Modifier.PUBLIC)
        || modifiers.contains(Modifier.PROTECTED)
        || methodClass.getKind().isInterface()) {
      return true;
    }
    // A method with package access is inherited by a class only if the class is in the same package
    // as the method's declaring class, and its superclass inherits the method too.  So each class
    // on the superclass chain from `clazz` to `methodClass` must be in that package.  (Only a class
    // can declare a method with package access, so the chain consists of superclasses.)
    PackageElement methodPackage = ElementUtils.enclosingPackage(methodClass);
    Element element = types.asElement(clazz);
    while (element instanceof TypeElement typeElement) {
      if (!ElementUtils.enclosingPackage(typeElement).equals(methodPackage)) {
        return false;
      }
      if (types.isSameType(types.erasure(typeElement.asType()), types.erasure(methodClassType))) {
        return true;
      }
      element = types.asElement(typeElement.getSuperclass());
    }
    return false;
  }

  /**
   * Returns true if {@code tree} is the {@code this} or {@code super} of {@code callerClass}, such
   * as {@code this}, {@code super}, or {@code C.this} where {@code C} is {@code callerClass}, or a
   * reference cast of one of them, rather than the {@code this} of a class that encloses {@code
   * callerClass}, such as {@code Outer.this}. See {@link #isCallersOwnReceiver} for why the test is
   * lexical.
   *
   * @param tree an expression tree
   * @param callerClass the innermost class that encloses {@code tree}, or null if it is unknown
   * @param types the type utilities
   * @return true if {@code tree} is the {@code this} or {@code super} of {@code callerClass}
   */
  public static boolean isCallersOwnThisOrSuper(
      ExpressionTree tree, @Nullable TypeMirror callerClass, Types types) {
    if (callerClass == null) {
      return false;
    }
    // A reference cast does not change which object an expression denotes, so `((C) this)` is
    // `this`.
    ExpressionTree receiverTree = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (receiverTree instanceof IdentifierTree identifierTree) {
      Name name = identifierTree.getName();
      return name.contentEquals("this") || name.contentEquals("super");
    }
    if (receiverTree instanceof MemberSelectTree memberSelectTree) {
      Name name = memberSelectTree.getIdentifier();
      if (!name.contentEquals("this") && !name.contentEquals("super")) {
        return false;
      }
      TypeMirror qualifier = TreeUtils.typeOf(memberSelectTree.getExpression());
      if (name.contentEquals("super") && isInterfaceType(qualifier)) {
        // `I.super`, for an interface `I`, denotes the current object.
        return true;
      }
      return types.isSameType(types.erasure(callerClass), types.erasure(qualifier));
    }
    return false;
  }

  /**
   * Returns true if assigning {@code other} might change the value of this expression: that is, if
   * {@code other} might denote a location (a variable, field, or array element) that this
   * expression or one of its subexpressions reads. For example, assigning {@code y.f} might change
   * the value of {@code x.f.g} if {@code x} and {@code y} might be the same object, but assigning
   * {@code y.h} does not change the value of {@code x.f.g}, nor of the local variable {@code x}.
   *
   * <p>This implementation conservatively returns true. A subclass that knows the locations it
   * reads overrides it.
   *
   * @param store the store, which determines whether two expressions might alias
   * @param other a local variable, field access, or array access that is assigned
   * @return true if assigning {@code other} might change the value of this expression
   */
  @Pure
  public boolean containsModifiableAliasOf(Store<?> store, JavaExpression other) {
    return true;
  }

  /**
   * Returns true if some subexpression is of the given class.
   *
   * <p>If you want to debug and determine <em>which</em> subexpression is of the given class, use
   * {@link #containedOfClass}.
   *
   * @param clazz the JavaExpression subclass to search for
   * @return true if some subexpression's class is the given class
   */
  @Pure
  public final boolean containsOfClass(Class<? extends JavaExpression> clazz) {
    return containedOfClass(clazz) != null;
  }

  /**
   * Returns the first subexpression whose class is the given class, or null.
   *
   * <p>This is intended as a diagnostic aid; most clients will use {@link #containsOfClass}.
   *
   * @param <T> the type corresponding to {@code clazz}
   * @param clazz the JavaExpression subclass to search for
   * @return the first subexpression whose class is the given class, or null
   */
  @Pure
  public abstract <T extends JavaExpression> @Nullable T containedOfClass(Class<T> clazz);

  /**
   * Returns true if some subexpression is {@link Unknown}.
   *
   * <p>If you want to debug and determine <em>which</em> subexpression is {@link Unknown}, use
   * {@link #containedUnknown}.
   *
   * @return true if some subexpression is {@link Unknown}
   */
  @Pure
  public final boolean containsUnknown() {
    return containsOfClass(Unknown.class);
  }

  /**
   * Returns the first subexpression whose class is {@link Unknown}, or null.
   *
   * <p>This is intended as a diagnostic aid; most clients will use {@link #containsUnknown}.
   *
   * @return the first subexpression whose class is {@link Unknown}, or null
   */
  @Pure
  public final @Nullable Unknown containedUnknown() {
    return containedOfClass(Unknown.class);
  }

  /**
   * Returns true if some subexpression is the literal {@code null} cast to a reference type, such
   * as {@code (Box) null}.
   *
   * <p>The printed form of such an expression contains a cast. {@link JavaExpressionParseUtil}
   * cannot parse some casts, such as {@code (List<?>) null}, whose type has type arguments.
   * Therefore, a client should not write the expression in an annotation that it infers.
   *
   * @return true if some subexpression is the literal {@code null} cast to a reference type
   * @see ValueLiteral#isCastNull
   */
  public final boolean containsCastNull() {
    AtomicBoolean found = new AtomicBoolean(false);
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitValueLiteral(ValueLiteral literalExpr, Void unused) {
        if (literalExpr.isCastNull()) {
          found.set(true);
        }
        return super.visitValueLiteral(literalExpr, unused);
      }
    }.scan(this, null);
    return found.get();
  }

  /**
   * Returns true if this expression, which is written in a contract of {@code constructor}, refers
   * to the object under construction, as {@code this} or as {@code super}. No expression at an
   * invocation {@code new C()} or {@code outer.new C()} denotes that object. In particular, it is
   * neither the caller's {@code this} nor the enclosing instance {@code outer}.
   *
   * <p>A {@code this} whose type is an enclosing class, such as the implicit receiver of a field of
   * an enclosing class, does not denote the object under construction.
   *
   * @param constructor the constructor in whose scope this expression was parsed
   * @return true if this expression refers to the object under construction
   */
  public final boolean containsObjectUnderConstruction(ExecutableElement constructor) {
    if (containsOfClass(SuperReference.class)) {
      return true;
    }
    Element constructedClass = constructor.getEnclosingElement();
    boolean[] found = {false};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitThisReference(ThisReference thisExpr, Void unused) {
        if (Objects.equals(constructedClass, TypesUtils.getTypeElement(thisExpr.getType()))) {
          found[0] = true;
        }
        return null;
      }
    }.scan(this, null);
    return found[0];
  }

  //
  // Viewpoint adaptation
  //

  /**
   * Viewpoint-adapts {@code this} to a field access with receiver {@code receiver}.
   *
   * @param receiver receiver of the field access
   * @return viewpoint-adapted version of this
   */
  public JavaExpression atFieldAccess(JavaExpression receiver) {
    return ViewpointAdaptJavaExpression.viewpointAdapt(this, receiver);
  }

  /**
   * Viewpoint-adapts {@code this} to the {@code methodTree} by converting any {@code
   * FormalParameter} into {@code LocalVariable}s.
   *
   * @param methodTree method declaration tree
   * @return viewpoint-adapted version of this
   */
  public final JavaExpression atMethodBody(MethodTree methodTree) {
    @SuppressWarnings("nullness:argument") // elementFromDeclaration is non-null for a parameter
    List<JavaExpression> parametersJe =
        CollectionsP.mapList(
            (VariableTree param) -> new LocalVariable(TreeUtils.elementFromDeclaration(param)),
            methodTree.getParameters());
    return ViewpointAdaptJavaExpression.viewpointAdapt(this, parametersJe);
  }

  /**
   * Viewpoint-adapts {@code this} to the {@code methodInvocationTree}.
   *
   * @param methodInvocationTree method invocation
   * @return viewpoint-adapted version of this
   */
  public final JavaExpression atMethodInvocation(MethodInvocationTree methodInvocationTree) {
    return atMethodInvocation(methodInvocationTree, UnaryOperator.identity());
  }

  /**
   * Returns the viewpoint adaptation of this expression to {@code methodInvocationTree}, after
   * applying {@code normalizer} to the receiver and to each argument of the invocation. This method
   * applies {@code normalizer} only to the call site's expressions, not to the parts of the result
   * that come from this expression.
   *
   * <p>For example, passing {@link #superToThis} as {@code normalizer} rewrites a field access such
   * as {@code super.f} in terms of {@code this}, while preserving a call such as {@code super.m()}
   * that is written literally in an argument. In any event, a receiver {@code super} becomes {@code
   * this}, so that a call written on the callee's {@code this} remains a virtual call; see {@code
   * calleeThisAtCall}.
   *
   * @param methodInvocationTree a method invocation
   * @param normalizer a function to apply to the receiver and to each argument of {@code
   *     methodInvocationTree}
   * @return the viewpoint adaptation of this expression to {@code methodInvocationTree}
   */
  public final JavaExpression atMethodInvocation(
      MethodInvocationTree methodInvocationTree, UnaryOperator<JavaExpression> normalizer) {
    return atMethodInvocation(methodInvocationTree, normalizer, null);
  }

  /**
   * Returns the viewpoint adaptation of this expression to {@code methodInvocationTree}, after
   * applying {@code normalizer} to the receiver and to each argument of the invocation, as {@link
   * #atMethodInvocation(MethodInvocationTree, UnaryOperator)} does.
   *
   * <p>If {@code callersThisType} is non-null, then the receiver of {@code methodInvocationTree} is
   * the caller's own {@code this} or {@code super} (see {@link #isCallersOwnReceiver}), and the
   * callee's {@code this} becomes a {@link ThisReference} whose type is {@code callersThisType}. A
   * {@link ThisReference} records only a type, so this lets a client distinguish the caller's
   * {@code this} from an enclosing instance whose type is a supertype of the caller's class. For
   * example, suppose that a non-static class {@code Inner} is nested in {@code Outer} and extends
   * it. Within {@code Inner}, the implicit receiver of a call of a method that {@code Inner}
   * inherits from {@code Outer} is a {@link ThisReference} whose type is {@code Outer}, just as
   * {@code Outer.this} is.
   *
   * @param methodInvocationTree a method invocation
   * @param normalizer a function to apply to the receiver and to each argument of {@code
   *     methodInvocationTree}
   * @param callersThisType the class of the caller's {@code this}, if the receiver of {@code
   *     methodInvocationTree} is the caller's own {@code this} or {@code super}; otherwise null
   * @return the viewpoint adaptation of this expression to {@code methodInvocationTree}
   */
  public final JavaExpression atMethodInvocation(
      MethodInvocationTree methodInvocationTree,
      UnaryOperator<JavaExpression> normalizer,
      @Nullable TypeMirror callersThisType) {
    JavaExpression receiverJe =
        callersThisType != null
            ? new ThisReference(callersThisType)
            : calleeThisAtCall(normalizer.apply(getReceiver(methodInvocationTree)));
    List<JavaExpression> argumentsJe =
        CollectionsP.mapList(
            normalizer,
            argumentTreesToJavaExpressions(
                TreeUtils.elementFromUse(methodInvocationTree),
                methodInvocationTree,
                methodInvocationTree.getArguments()));
    return ViewpointAdaptJavaExpression.viewpointAdapt(this, receiverJe, argumentsJe);
  }

  /**
   * Viewpoint-adapts {@code this} to the {@code invocationNode}.
   *
   * @param invocationNode method invocation
   * @return viewpoint-adapted version of this
   */
  public final JavaExpression atMethodInvocation(MethodInvocationNode invocationNode) {
    JavaExpression receiverJe = calleeThisAtCall(getReceiver(invocationNode));
    List<JavaExpression> argumentsJe =
        CollectionsP.mapList(JavaExpression::fromNode, invocationNode.getArguments());
    return ViewpointAdaptJavaExpression.viewpointAdapt(this, receiverJe, argumentsJe);
  }

  /**
   * Returns the expression that replaces the callee's {@code this} when viewpoint-adapting to a
   * method invocation whose receiver is {@code receiverJe}: {@code receiverJe} itself, or {@code
   * this} if {@code receiverJe} is {@code super}.
   *
   * <p>The receiver {@code super} of a call {@code super.m()} only selects which method to invoke;
   * the callee's {@code this} is the object that the caller calls {@code this}. Within the callee,
   * a call {@code this.n()} dispatches on the run-time class of that object, just as the caller's
   * {@code this.n()} does. Replacing the callee's {@code this} by {@code super} would yield {@code
   * super.n()}, which invokes the superclass's {@code n} directly.
   *
   * @param receiverJe the receiver of a method invocation
   * @return the expression that replaces the callee's {@code this}
   */
  private static JavaExpression calleeThisAtCall(JavaExpression receiverJe) {
    if (receiverJe instanceof SuperReference) {
      return new ThisReference(receiverJe.getType());
    }
    return receiverJe;
  }

  /**
   * Viewpoint-adapts {@code this} to the {@code newClassTree}.
   *
   * @param newClassTree constructor invocation
   * @return viewpoint-adapted version of this
   */
  public JavaExpression atConstructorInvocation(NewClassTree newClassTree) {
    return atConstructorInvocation(newClassTree, UnaryOperator.identity());
  }

  /**
   * Returns the viewpoint adaptation of this expression to {@code newClassTree}, after applying
   * {@code normalizer} to the receiver and to each argument of the invocation. Only the call site's
   * expressions are normalized; the parts of the result that come from this expression are not.
   *
   * @param newClassTree a constructor invocation
   * @param normalizer a function to apply to the receiver and to each argument of {@code
   *     newClassTree}
   * @return the viewpoint adaptation of this expression to {@code newClassTree}
   * @see #atMethodInvocation(MethodInvocationTree, UnaryOperator)
   */
  public JavaExpression atConstructorInvocation(
      NewClassTree newClassTree, UnaryOperator<JavaExpression> normalizer) {
    JavaExpression receiverJe = normalizer.apply(getReceiver(newClassTree));
    // For an anonymous class, use the super constructor, whose parameters correspond to the
    // arguments.  The anonymous constructor may have an extra parameter for the enclosing instance.
    List<JavaExpression> argumentsJe =
        CollectionsP.mapList(
            normalizer,
            argumentTreesToJavaExpressions(
                TreeUtils.getSuperConstructor(newClassTree),
                newClassTree,
                newClassTree.getArguments()));
    return ViewpointAdaptJavaExpression.viewpointAdaptToConstructorInvocation(
        this, receiverJe, argumentsJe);
  }

  //
  // Printing
  //

  /**
   * Returns the printed form of this expression, as it should appear immediately before a postfix
   * operation, such as a method call {@code .m()} or an array access {@code [i]}. The result is
   * parenthesized if appending a postfix operation to the unparenthesized form could regroup it or
   * could yield text that does not parse. For example, the binary operation {@code a + b} yields
   * {@code (a + b)}, so that a method call on it prints as {@code (a + b).trim()} rather than as
   * {@code a + b.trim()}, which means something different; and the numeric literal {@code 5} yields
   * {@code (5)}, because {@code 5.intValue()} does not parse.
   *
   * @return the printed form of this expression, parenthesized if appending a postfix operation to
   *     the unparenthesized form could regroup it or could yield text that does not parse
   */
  @Pure
  public String toStringAsPostfixOperand() {
    boolean needsParentheses;
    if (this instanceof LocalVariable
        || this instanceof FormalParameter
        || this instanceof FieldAccess
        || this instanceof MethodCall
        || this instanceof ArrayAccess
        || this instanceof IteratedCollectionElement
        || this instanceof ThisReference
        || this instanceof SuperReference
        || this instanceof ClassName) {
      needsParentheses = false;
    } else if (this instanceof ValueLiteral valueLiteral) {
      // A numeric literal can be negative, as in `-1.intValue()`, or can absorb the dot, as in
      // `5.intValue()`.  A null literal cast to a reference type prints as a cast, as in
      // `((Box) null).m()`.  Other literals, such as `"abc"`, `'c'`, `true`, and `null`, are
      // atomic.
      needsParentheses = valueLiteral.getValue() instanceof Number || valueLiteral.isCastNull();
    } else {
      // For example, a binary or unary operation, an array creation, or an unknown expression such
      // as a cast or a conditional expression.
      needsParentheses = true;
    }
    return needsParentheses ? "(" + this + ")" : toString();
  }

  //
  // Visitor and debugging
  //

  /**
   * Formats this verbosely, for debugging.
   *
   * @return a verbose string representation of this
   */
  @Pure
  public String toStringDebug() {
    return String.format("%s(%s): %s", getClass().getSimpleName(), type, toString());
  }

  /**
   * Accept method of the visitor pattern.
   *
   * @param visitor the visitor to be applied to this JavaExpression
   * @param p the parameter for this operation
   * @param <R> result type of the operation
   * @param <P> parameter type
   * @return the result of visiting this
   */
  public abstract <R, P> R accept(JavaExpressionVisitor<R, P> visitor, P p);

  //
  // Static methods
  //

  /**
   * Returns the Java expression for a {@link FieldAccessNode}. The result might contain {@link
   * Unknown} as receiver.
   *
   * @param node the FieldAccessNode to convert to a JavaExpression
   * @return the {@link FieldAccess} or {@link ClassName} that corresponds to {@code node}
   */
  @SideEffectFree
  public static JavaExpression fromNodeFieldAccess(FieldAccessNode node) {
    Node receiverNode = node.getReceiver();
    String fieldName = node.getFieldName();
    if (fieldName.equals("this")) {
      // The CFG represents "className.this" as a FieldAccessNode, but it isn't a field
      // access.
      return new ThisReference(receiverNode.getType());
    } else if (fieldName.equals("class")) {
      // The CFG represents "className.class" as a FieldAccessNode; bit it is a class literal.
      return new ClassName(receiverNode.getType());
    } else if (fieldName.equals("super") && isInterfaceType(receiverNode.getType())) {
      // The CFG represents "I.super" as a FieldAccessNode, but it is the current object.
      return new SuperReference(receiverNode.getType());
    }
    JavaExpression receiver;
    if (node.isStatic()) {
      receiver = new ClassName(receiverNode.getType());
    } else {
      receiver = fromNode(receiverNode);
    }
    return new FieldAccess(receiver, node);
  }

  /**
   * Returns true if {@code type} is an interface type. {@code I.super}, for an interface {@code I},
   * is legal only if {@code I} is a direct superinterface of the current class, and it denotes the
   * current object, just as an unqualified {@code super} does. By contrast, {@code C.super} for a
   * class {@code C} might denote an enclosing instance.
   *
   * @param type the qualifier of a qualified {@code super}
   * @return true if {@code type} is an interface type
   */
  public static boolean isInterfaceType(TypeMirror type) {
    return type.getKind() == TypeKind.DECLARED
        && ((DeclaredType) type).asElement().getKind() == ElementKind.INTERFACE;
  }

  /**
   * Returns the internal representation (as an {@link ArrayAccess}) of an {@link ArrayAccessNode}.
   * The result might contain {@link Unknown} as receiver.
   *
   * @param node the ArrayAccessNode to convert to a JavaExpression
   * @return the internal representation (as an {@link ArrayAccess}) of an {@link ArrayAccessNode}.
   *     Can contain {@link Unknown} as receiver.
   */
  @SideEffectFree
  public static ArrayAccess fromArrayAccess(ArrayAccessNode node) {
    JavaExpression array = fromNode(node.getArray());
    JavaExpression index = fromNode(node.getIndex());
    return new ArrayAccess(node.getType(), array, index);
  }

  /**
   * We ignore operations such as widening and narrowing when computing the internal representation.
   *
   * @param receiverNode a node to convert to a JavaExpression
   * @return the internal representation of the given node. Might contain {@link Unknown}.
   */
  @SideEffectFree
  public static JavaExpression fromNode(Node receiverNode) {
    JavaExpression result = null;
    if (receiverNode instanceof FieldAccessNode fieldAccessNode) {
      result = fromNodeFieldAccess(fieldAccessNode);
    } else if (receiverNode instanceof ThisNode) {
      result = new ThisReference(receiverNode.getType());
    } else if (receiverNode instanceof SuperNode) {
      result = new SuperReference(receiverNode.getType());
    } else if (receiverNode instanceof LocalVariableNode lv) {
      result = new LocalVariable(lv);
    } else if (receiverNode instanceof ArrayAccessNode a) {
      result = fromArrayAccess(a);
    } else if (receiverNode instanceof StringConversionNode stringConversionNode) {
      // ignore string conversion
      return fromNode(stringConversionNode.getOperand());
    } else if (receiverNode instanceof WideningConversionNode wideningConversionNode) {
      // ignore widening
      return fromNode(wideningConversionNode.getOperand());
    } else if (receiverNode instanceof NarrowingConversionNode narrowingConversionNode) {
      // ignore narrowing
      return fromNode(narrowingConversionNode.getOperand());
    } else if (receiverNode instanceof UnaryOperationNode uopn) {
      return new UnaryOperation(uopn, fromNode(uopn.getOperand()));
    } else if (receiverNode instanceof BinaryOperationNode bopn) {
      return new BinaryOperation(
          bopn, fromNode(bopn.getLeftOperand()), fromNode(bopn.getRightOperand()));
    } else if (receiverNode instanceof ClassNameNode cn) {
      result = new ClassName(cn.getType());
    } else if (receiverNode instanceof ValueLiteralNode vn) {
      result = new ValueLiteral(vn.getType(), vn);
    } else if (receiverNode instanceof TypeCastNode typeCastNode) {
      result = isNullNode(typeCastNode) ? nullOfType(typeCastNode.getType()) : null;
    } else if (receiverNode instanceof ArrayCreationNode an) {
      List<@Nullable JavaExpression> dimensions =
          CollectionsP.mapList(JavaExpression::fromNode, an.getDimensions());
      List<JavaExpression> initializers =
          CollectionsP.mapList(JavaExpression::fromNode, an.getInitializers());
      result = new ArrayCreation(an.getType(), dimensions, initializers);
    } else if (receiverNode instanceof MethodInvocationNode mn) {
      MethodInvocationTree t = mn.getTree();
      ExecutableElement invokedMethod;
      if (t == null) {
        // The method invocation node has no tree.
        invokedMethod = mn.getTarget().getMethod();
      } else {
        assert TreeUtils.isUseOfElement(t) : "@AssumeAssertion(nullness): tree kind";
        invokedMethod = TreeUtils.elementFromUse(t);
      }

      // Note that the method might be nondeterministic.
      List<JavaExpression> parameters =
          CollectionsP.mapList(JavaExpression::fromNode, mn.getArguments());
      JavaExpression methodReceiver;
      if (ElementUtils.isStatic(invokedMethod)) {
        methodReceiver = new ClassName(mn.getTarget().getReceiver().getType());
      } else {
        methodReceiver = fromNode(mn.getTarget().getReceiver());
      }
      result = new MethodCall(mn.getType(), invokedMethod, methodReceiver, parameters);
    }

    if (result == null) {
      result = new Unknown(receiverNode);
    }
    return result;
  }

  /**
   * Converts a javac {@link ExpressionTree} to a CF JavaExpression. The result might contain {@link
   * Unknown}.
   *
   * <p>We ignore operations such as widening and narrowing when computing the JavaExpression.
   *
   * @param tree a javac tree
   * @return a JavaExpression for the given javac tree
   */
  @SideEffectFree
  public static JavaExpression fromTree(ExpressionTree tree) {
    JavaExpression result;
    switch (tree.getKind()) {
      case ARRAY_ACCESS -> {
        ArrayAccessTree a = (ArrayAccessTree) tree;
        JavaExpression arrayAccessExpression = fromTree(a.getExpression());
        JavaExpression index = fromTree(a.getIndex());
        result = new ArrayAccess(TreeUtils.typeOf(a), arrayAccessExpression, index);
      }
      case BOOLEAN_LITERAL,
          CHAR_LITERAL,
          DOUBLE_LITERAL,
          FLOAT_LITERAL,
          INT_LITERAL,
          LONG_LITERAL,
          NULL_LITERAL,
          STRING_LITERAL -> {
        LiteralTree vn = (LiteralTree) tree;
        result = new ValueLiteral(TreeUtils.typeOf(tree), vn.getValue());
      }
      case NEW_ARRAY -> {
        NewArrayTree newArrayTree = (NewArrayTree) tree;
        List<@Nullable JavaExpression> dimensions;
        if (newArrayTree.getDimensions() == null) {
          dimensions = Collections.emptyList();
        } else {
          dimensions = new ArrayList<>(newArrayTree.getDimensions().size());
          for (ExpressionTree dimension : newArrayTree.getDimensions()) {
            dimensions.add(fromTree(dimension));
          }
        }
        List<JavaExpression> initializers;
        if (newArrayTree.getInitializers() == null) {
          initializers = Collections.emptyList();
        } else {
          initializers = new ArrayList<>(newArrayTree.getInitializers().size());
          for (ExpressionTree initializer : newArrayTree.getInitializers()) {
            initializers.add(fromTree(initializer));
          }
        }
        result = new ArrayCreation(TreeUtils.typeOf(tree), dimensions, initializers);
      }
      case METHOD_INVOCATION -> {
        MethodInvocationTree mn = (MethodInvocationTree) tree;
        assert TreeUtils.isUseOfElement(mn) : "@AssumeAssertion(nullness): tree kind";
        ExecutableElement invokedMethod = TreeUtils.elementFromUse(mn);

        // Note that the method might be nondeterministic.
        List<JavaExpression> parameters =
            CollectionsP.mapList(JavaExpression::fromTree, mn.getArguments());
        JavaExpression methodReceiver;
        if (ElementUtils.isStatic(invokedMethod)) {
          @SuppressWarnings("nullness:assignment" // enclosingTypeElement(ExecutableElement):
          // @NonNull
          )
          @NonNull TypeElement methodType = ElementUtils.enclosingTypeElement(invokedMethod);
          methodReceiver = new ClassName(methodType.asType());
        } else {
          methodReceiver = getReceiver(mn);
        }
        TypeMirror resultType = TreeUtils.typeOf(mn);
        result = new MethodCall(resultType, invokedMethod, methodReceiver, parameters);
      }
      case MEMBER_SELECT -> result = fromMemberSelect((MemberSelectTree) tree);
      case IDENTIFIER -> {
        IdentifierTree identifierTree = (IdentifierTree) tree;
        TypeMirror typeOfId = TreeUtils.typeOf(identifierTree);
        Name identifierName = identifierTree.getName();
        if (identifierName.contentEquals("this")) {
          return new ThisReference(typeOfId);
        } else if (identifierName.contentEquals("super")) {
          return new SuperReference(typeOfId);
        }
        assert TreeUtils.isUseOfElement(identifierTree) : "@AssumeAssertion(nullness): tree kind";
        Element ele = TreeUtils.elementFromUse(identifierTree);
        if (ele == null) {
          result = null;
        } else if (ElementUtils.isTypeElement(ele)) {
          result = new ClassName(ele.asType());
        } else {
          result = fromVariableElement(typeOfId, (VariableElement) ele, identifierTree);
        }
      }
      case PARENTHESIZED -> {
        return fromTree(((ParenthesizedTree) tree).getExpression());
      }
      case TYPE_CAST -> {
        // Do not convert the operand unless it is the literal `null`:  there is no
        // `JavaExpression` for any other cast, and converting the operand of each of a chain of
        // casts would be wasted work.
        TypeCastTree typeCastTree = (TypeCastTree) tree;
        ExpressionTree uncast = TreeUtils.withoutParensOrReferenceCasts(typeCastTree);
        // Use the written type.  The type of `typeCastTree` itself is captured: for
        // `(List<?>) null`, it is `List<capture#1 of ?>`, which is not valid Java when printed.
        result =
            uncast.getKind() == Tree.Kind.NULL_LITERAL
                ? nullOfType(TreeUtils.typeOf(typeCastTree.getType()))
                : null;
      }
      case UNARY_PLUS -> {
        JavaExpression operand = fromTree(((UnaryTree) tree).getExpression());
        TypeMirror type = TreeUtils.typeOf(tree);
        // The type of a unary plus is primitive, so it is the same as the operand's type if their
        // kinds are the same.  Otherwise, unary numeric promotion changes the type, as for a byte.
        if (type.getKind() == operand.getType().getKind()) {
          return operand;
        }
        return new UnaryOperation(type, tree.getKind(), operand);
      }
      case BITWISE_COMPLEMENT,
          LOGICAL_COMPLEMENT,
          POSTFIX_DECREMENT,
          POSTFIX_INCREMENT,
          PREFIX_DECREMENT,
          PREFIX_INCREMENT,
          UNARY_MINUS -> {
        JavaExpression operand = fromTree(((UnaryTree) tree).getExpression());
        return new UnaryOperation(TreeUtils.typeOf(tree), tree.getKind(), operand);
      }
      case CONDITIONAL_AND,
          CONDITIONAL_OR,
          DIVIDE,
          EQUAL_TO,
          GREATER_THAN,
          GREATER_THAN_EQUAL,
          LEFT_SHIFT,
          LESS_THAN,
          LESS_THAN_EQUAL,
          MINUS,
          MULTIPLY,
          NOT_EQUAL_TO,
          OR,
          PLUS,
          REMAINDER,
          RIGHT_SHIFT,
          UNSIGNED_RIGHT_SHIFT,
          XOR -> {
        BinaryTree binaryTree = (BinaryTree) tree;
        JavaExpression left = fromTree(binaryTree.getLeftOperand());
        JavaExpression right = fromTree(binaryTree.getRightOperand());
        return new BinaryOperation(TreeUtils.typeOf(tree), tree.getKind(), left, right);
      }
      default -> result = null;
    }

    if (result == null) {
      result = new Unknown(tree);
    }
    return result;
  }

  /**
   * Returns true if {@code node} is the literal {@code null}, possibly within casts to reference
   * types. A cast of {@code null} to a reference type is {@code null}. This does not convert the
   * operands of the casts to {@code JavaExpression}s.
   *
   * @param node a node
   * @return true if {@code node} is the literal {@code null}, possibly cast to reference types
   */
  private static boolean isNullNode(Node node) {
    while (node instanceof TypeCastNode typeCastNode
        && !typeCastNode.getType().getKind().isPrimitive()) {
      node = typeCastNode.getOperand();
    }
    return node instanceof NullLiteralNode;
  }

  /**
   * Returns the literal {@code null} of the given type, which is the value of a cast of {@code
   * null} to that type.
   *
   * @param type the reference type that is written in a cast of {@code null}
   * @return the literal {@code null} of type {@code type}
   */
  private static ValueLiteral nullOfType(TypeMirror type) {
    // The cast to Object selects the `ValueLiteral(TypeMirror, Object)` constructor rather than
    // `ValueLiteral(TypeMirror, ValueLiteralNode)`, which would dereference its argument.
    return new ValueLiteral(type, (Object) null);
  }

  /**
   * Returns the Java expression corresponding to the given variable tree {@code tree}.
   *
   * @param tree a variable tree
   * @return a JavaExpression for {@code tree}
   */
  @SideEffectFree
  public static JavaExpression fromVariableTree(VariableTree tree) {
    return fromVariableElement(
        TreeUtils.typeOf(tree), TreeUtils.elementFromDeclaration(tree), tree);
  }

  /**
   * Returns the Java expression corresponding to the given variable element {@code ele}.
   *
   * @param typeOfEle the type of {@code ele}
   * @param ele element whose JavaExpression is returned
   * @param tree the tree for the variable
   * @return the Java expression corresponding to the given variable element {@code ele}
   */
  private static JavaExpression fromVariableElement(
      TypeMirror typeOfEle, @Nullable VariableElement ele, Tree tree) {
    if (ele == null) {
      return new Unknown(tree);
    }
    switch (ele.getKind()) {
      case LOCAL_VARIABLE, RESOURCE_VARIABLE, EXCEPTION_PARAMETER, PARAMETER, BINDING_VARIABLE -> {
        return new LocalVariable(ele);
      }
      case FIELD, ENUM_CONSTANT -> {
        // Implicit access expression, such as "this" or a class name
        JavaExpression fieldAccessExpression;
        @SuppressWarnings("nullness:dereference.of.nullable") // a field has enclosing class
        TypeMirror enclosingTypeElement = ElementUtils.enclosingTypeElement(ele).asType();
        if (ElementUtils.isStatic(ele)) {
          fieldAccessExpression = new ClassName(enclosingTypeElement);
        } else {
          fieldAccessExpression = new ThisReference(enclosingTypeElement);
        }
        return new FieldAccess(fieldAccessExpression, typeOfEle, ele);
      }
      default ->
          throw new BugInCF(
              "Unexpected kind of VariableTree: kind: %s element: %s", ele.getKind(), ele);
    }
  }

  /**
   * Creates a JavaExpression from the {@code memberSelectTree}.
   *
   * @param memberSelectTree tree
   * @return a JavaExpression for {@code memberSelectTree}
   */
  @SideEffectFree
  private static JavaExpression fromMemberSelect(MemberSelectTree memberSelectTree) {
    TypeMirror expressionType = TreeUtils.typeOf(memberSelectTree.getExpression());
    if (TreeUtils.isClassLiteral(memberSelectTree)) {
      // the identifier is "class"
      return new ClassName(expressionType);
    }
    if (TreeUtils.isExplicitThisDereference(memberSelectTree)) {
      // the identifier is "class"
      return new ThisReference(expressionType);
    }
    if (memberSelectTree.getIdentifier().contentEquals("super")
        && isInterfaceType(expressionType)) {
      // `I.super`, for an interface `I`, denotes the current object, just as `super` does.
      return new SuperReference(expressionType);
    }

    assert TreeUtils.isUseOfElement(memberSelectTree) : "@AssumeAssertion(nullness): tree kind";
    Element ele = TreeUtils.elementFromUse(memberSelectTree);
    if (ElementUtils.isTypeElement(ele)) {
      // o instanceof MyClass.InnerClass
      // o instanceof MyClass.InnerInterface
      TypeMirror selectType = TreeUtils.typeOf(memberSelectTree);
      return new ClassName(selectType);
    }
    switch (ele.getKind()) {
      case METHOD, CONSTRUCTOR -> {
        return fromTree(memberSelectTree.getExpression());
      }
      case ENUM_CONSTANT, FIELD -> {
        TypeMirror fieldType = TreeUtils.typeOf(memberSelectTree);
        JavaExpression je = fromTree(memberSelectTree.getExpression());
        return new FieldAccess(je, fieldType, (VariableElement) ele);
      }
      default -> throw new BugInCF("Unexpected element kind: %s element: %s", ele.getKind(), ele);
    }
  }

  /**
   * Returns the parameters of {@code methodEle} as {@link LocalVariable}s.
   *
   * @param methodEle the method element
   * @return list of parameters as {@link LocalVariable}s
   */
  public static List<JavaExpression> getParametersAsLocalVariables(ExecutableElement methodEle) {
    return CollectionsP.mapList(LocalVariable::new, methodEle.getParameters());
  }

  /**
   * Returns the parameters of {@code methodEle} as {@link FormalParameter}s.
   *
   * @param methodEle the method element
   * @return list of parameters as {@link FormalParameter}s
   */
  public static List<FormalParameter> getFormalParameters(ExecutableElement methodEle) {
    List<FormalParameter> parameters = new ArrayList<>(methodEle.getParameters().size());
    int oneBasedIndex = 1;
    for (VariableElement variableElement : methodEle.getParameters()) {
      parameters.add(new FormalParameter(oneBasedIndex, variableElement));
      oneBasedIndex++;
    }
    return parameters;
  }

  //
  // Obtaining the receiver from a non-JavaExpression
  //

  /**
   * Returns the receiver of the given invocation.
   *
   * @param accessTree a method or constructor invocation
   * @return the receiver of the given invocation
   */
  @SideEffectFree
  public static JavaExpression getReceiver(ExpressionTree accessTree) {
    // TODO: Handle field accesses too?
    assert accessTree instanceof MethodInvocationTree || accessTree instanceof NewClassTree;
    ExpressionTree receiverTree = getExplicitReceiverTree(accessTree);
    if (receiverTree != null) {
      return fromTree(receiverTree);
    } else {
      Element ele = TreeUtils.elementFromUse(accessTree);
      if (ele == null) {
        throw new BugInCF("TreeUtils.elementFromUse(" + accessTree + ") => null");
      }
      return getImplicitReceiver(ele);
    }
  }

  /**
   * Returns the receiver of the given method invocation.
   *
   * <p>Like {@link #getReceiver(ExpressionTree)}, this treats the receiver of a qualified
   * superclass constructor invocation {@code outer.super(...)} as the object under construction,
   * not as {@code outer}.
   *
   * @param invocationNode a method invocation
   * @return the receiver of the given invocation
   */
  @SideEffectFree
  public static JavaExpression getReceiver(MethodInvocationNode invocationNode) {
    MethodInvocationTree invocationTree = invocationNode.getTree();
    if (invocationTree != null && TreeUtils.isSuperConstructorCall(invocationTree)) {
      return getImplicitReceiver(invocationNode.getTarget().getMethod());
    }
    return fromNode(invocationNode.getTarget().getReceiver());
  }

  /**
   * Returns the explicit receiver of the given method or constructor invocation, or null if it has
   * none.
   *
   * <p>This differs from {@link TreeUtils#getReceiverTree} for a qualified superclass constructor
   * invocation {@code outer.super(...)}: for it, this returns null. The qualifier {@code outer} is
   * the enclosing instance of the object under construction. The receiver is the object under
   * construction, which is implicit, just as it is for an unqualified {@code super(...)}.
   *
   * @param accessTree a method or constructor invocation
   * @return the explicit receiver of the given invocation, or null if it has none
   */
  public static @Nullable ExpressionTree getExplicitReceiverTree(ExpressionTree accessTree) {
    if (accessTree instanceof MethodInvocationTree invocationTree
        && TreeUtils.isSuperConstructorCall(invocationTree)) {
      return null;
    }
    return TreeUtils.getReceiverTree(accessTree);
  }

  /**
   * Returns the implicit receiver of ele.
   *
   * <p>Returns either a new ClassName or a new ThisReference depending on whether ele is static or
   * not. The passed element must be a field, method, or class.
   *
   * <p>When this returns a ThisReference, its type is the class that declares {@code ele}, which is
   * not necessarily the type of {@code this} at the invocation site.
   *
   * @param ele a field, method, or class
   * @return either a new ClassName or a new ThisReference depending on whether ele is static or not
   */
  public static JavaExpression getImplicitReceiver(Element ele) {
    TypeElement enclosingTypeElement = ElementUtils.enclosingTypeElement(ele);
    if (enclosingTypeElement == null) {
      throw new BugInCF("getImplicitReceiver's arg has no enclosing type: " + ele);
    }
    TypeMirror enclosingType = enclosingTypeElement.asType();
    if (ElementUtils.isStatic(ele)) {
      return new ClassName(enclosingType);
    } else {
      return new ThisReference(enclosingType);
    }
  }

  /**
   * Returns either a new ClassName or ThisReference JavaExpression object for the enclosingType.
   *
   * <p>The Tree should be an expression or a statement that does not have a receiver or an implicit
   * receiver. For example, a local variable declaration.
   *
   * @param path a tree path
   * @param enclosingType type of the enclosing type
   * @return a new {@link ClassName} or {@link ThisReference} that is a JavaExpression object for
   *     the enclosingType
   */
  public static JavaExpression getPseudoReceiver(TreePath path, TypeMirror enclosingType) {
    if (TreePathUtil.isTreeInStaticScope(path)) {
      return new ClassName(enclosingType);
    } else {
      return new ThisReference(enclosingType);
    }
  }

  //
  // End of receiver methods
  //

  /**
   * Converts method or constructor arguments from Trees to JavaExpressions, accounting for varargs.
   *
   * @param method the method or constructor being invoked
   * @param invocation the method or constructor invocation
   * @param argTrees the arguments to the method or constructor
   * @return the arguments, as JavaExpressions
   */
  private static List<JavaExpression> argumentTreesToJavaExpressions(
      ExecutableElement method,
      ExpressionTree invocation,
      List<? extends ExpressionTree> argTrees) {
    // A call that passes an array to the varargs parameter is not a varargs call.
    if (method.isVarArgs() && TreeUtils.isVarargsCall(invocation)) {
      List<JavaExpression> result = new ArrayList<>(method.getParameters().size());
      for (int i = 0; i < method.getParameters().size() - 1; i++) {
        result.add(fromTree(argTrees.get(i)));
      }

      List<JavaExpression> varargArgs =
          new ArrayList<>(argTrees.size() - method.getParameters().size() + 1);
      for (int i = method.getParameters().size() - 1; i < argTrees.size(); i++) {
        varargArgs.add(fromTree(argTrees.get(i)));
      }
      Element varargsElement = method.getParameters().get(method.getParameters().size() - 1);
      TypeMirror tm = ElementUtils.getType(varargsElement);
      result.add(new ArrayCreation(tm, Collections.emptyList(), varargArgs));

      return result;
    }

    return CollectionsP.mapList(JavaExpression::fromTree, argTrees);
  }
}
