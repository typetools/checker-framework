package org.checkerframework.common.delegation;

import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.VariableTree;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.delegation.qual.Delegate;
import org.checkerframework.framework.source.SourceVisitor;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * The visitor for the Delegation Checker. See the {@link DelegationChecker} documentation for the
 * checks that this class performs.
 *
 * @checker_framework.manual #delegation-checker Delegation Checker
 */
public class DelegationVisitor extends SourceVisitor<Void, Void> {

  /** The canonical name of the {@link Delegate} annotation. */
  private static final String DELEGATE_NAME = Delegate.class.getCanonicalName();

  /** The checker that is using this visitor. */
  private final DelegationChecker checker;

  /**
   * For each class that encloses the tree currently being visited, its field that is annotated with
   * {@link Delegate}. The innermost class is the last element. An element is null if the
   * corresponding class does not have exactly one field annotated with {@link Delegate}.
   */
  private final List<@Nullable VariableTree> delegates = new ArrayList<>();

  /**
   * Creates a DelegationVisitor.
   *
   * @param checker the associated checker
   */
  public DelegationVisitor(DelegationChecker checker) {
    super(checker);
    this.checker = checker;
  }

  /**
   * Returns the field annotated with {@link Delegate} of the innermost class that encloses the tree
   * currently being visited, or null if that class does not have exactly one such field.
   *
   * @return the delegate field of the class currently being visited, or null
   */
  private @Nullable VariableTree currentDelegate() {
    return delegates.isEmpty() ? null : delegates.get(delegates.size() - 1);
  }

  @Override
  public Void visitClass(ClassTree tree, Void p) {
    if (checker.shouldSkipDefs(tree) || checker.shouldSkipFiles(tree)) {
      return null;
    }
    List<VariableTree> delegateFields = getDelegateFields(tree);
    if (delegateFields.size() > 1) {
      for (VariableTree delegateField : delegateFields) {
        checker.reportError(delegateField, "multiple.delegate.annotations");
      }
    }
    // A class with no delegate field is not a delegator, and a class with multiple delegate fields
    // has already been reported as erroneous.  In neither case is any further check performed on
    // the class's methods.
    VariableTree delegate = delegateFields.size() == 1 ? delegateFields.get(0) : null;
    delegates.add(delegate);
    try {
      return super.visitClass(tree, p);
    } finally {
      delegates.remove(delegates.size() - 1);
    }
  }

  @Override
  public Void visitMethod(MethodTree tree, Void p) {
    checkDelegatedCall(tree);
    return super.visitMethod(tree, p);
  }

  /**
   * Issues a warning if the given method, which is declared in a delegator, does not delegate.
   * Performs no check if the method's enclosing class is not a delegator, if the method does not
   * override a supertype's method, or if the method is abstract. Issues the warning for every
   * native method, because the checker cannot see whether a native method delegates.
   *
   * @param tree a method declaration
   */
  private void checkDelegatedCall(MethodTree tree) {
    VariableTree delegate = currentDelegate();
    if (delegate == null || !isOverride(tree)) {
      return;
    }
    BlockTree body = tree.getBody();
    if (body == null) {
      // An abstract method has no implementation to check.
      if (tree.getModifiers().getFlags().contains(Modifier.NATIVE)) {
        checker.reportWarning(tree, "invalid.delegate", tree.getName(), delegate.getName());
      }
      return;
    }
    // A delegator may refuse to support an operation rather than delegating it.
    if (throwsException(body, UnsupportedOperationException.class)) {
      return;
    }
    MethodInvocationTree candidateDelegateCall = getSoleMethodInvocation(body);
    if (candidateDelegateCall == null
        || !isValidDelegateCall(tree, candidateDelegateCall, delegate)) {
      checker.reportWarning(tree, "invalid.delegate", tree.getName(), delegate.getName());
    }
  }

  /**
   * Returns true if the given method declaration overrides or implements a method of a supertype.
   *
   * <p>This does not depend on the method being annotated with {@link Override}, which is optional.
   *
   * @param tree a method declaration
   * @return true if the method overrides or implements a method of a supertype
   */
  private boolean isOverride(MethodTree tree) {
    ExecutableElement methodElt = TreeUtils.elementFromDeclaration(tree);
    return methodElt != null && !ElementUtils.getOverriddenMethods(methodElt, types).isEmpty();
  }

  /**
   * Returns true if the given method call is a valid delegate call for the given enclosing method.
   *
   * <p>A delegate call must fulfill the following properties: its receiver is the given delegate
   * field, the method that it invokes is the enclosing method or is overridden by it, and its
   * arguments are the enclosing method's formal parameters, in order.
   *
   * @param enclosingMethod the method whose body is {@code delegatedMethodCall}
   * @param delegatedMethodCall the delegated method call
   * @param delegate the field annotated with {@link Delegate}
   * @return true if the given method call is a valid delegate call for the enclosing method
   */
  private boolean isValidDelegateCall(
      MethodTree enclosingMethod, MethodInvocationTree delegatedMethodCall, VariableTree delegate) {
    ExpressionTree methodSelectTree = delegatedMethodCall.getMethodSelect();
    if (!(methodSelectTree instanceof MemberSelectTree fieldAccessTree)) {
      return false;
    }
    ExpressionTree receiver = TreeUtils.withoutParens(fieldAccessTree.getExpression());
    VariableElement receiverField = TreeUtils.asFieldAccess(receiver);
    if (!Objects.equals(receiverField, TreeUtils.elementFromDeclaration(delegate))) {
      return false;
    }
    // The delegate field must be that of the current instance:  `list` or `this.list`, but not
    // `other.list`.
    if (receiver instanceof MemberSelectTree receiverSelect
        && !TreeUtils.isExplicitThisDereference(
            TreeUtils.withoutParens(receiverSelect.getExpression()))) {
      return false;
    }
    ExecutableElement enclosingMethodElt = TreeUtils.elementFromDeclaration(enclosingMethod);
    ExecutableElement delegatedMethodElt = TreeUtils.elementFromUse(delegatedMethodCall);
    return enclosingMethodElt != null
        && isSameMethod(enclosingMethodElt, delegatedMethodElt, TreeUtils.typeOf(receiver))
        && argumentsAreFormalParameters(enclosingMethod, delegatedMethodCall);
  }

  /**
   * Returns true if the two methods are the same method: that is, they are the same element, one
   * overrides the other, or both override some common method. Overriding of a method of {@code
   * method1} is also determined in the context of the delegate's type, so that {@code method2} may
   * be an implementation that the delegate's class inherits.
   *
   * <p>This is more permissive than {@link ElementUtils#isMethod}, which requires the first
   * method's declaring class to be a subtype of the second method's declaring class. That
   * requirement does not hold for a delegator that implements an interface but whose delegate field
   * is declared using a concrete implementation type.
   *
   * @param method1 a method of the delegator
   * @param method2 a method that is invoked on the delegate
   * @param delegateType the type of the delegate
   * @return true if the two methods are the same method
   */
  private boolean isSameMethod(
      ExecutableElement method1, ExecutableElement method2, TypeMirror delegateType) {
    if (method1.equals(method2)) {
      return true;
    }
    Set<ExecutableElement> method1Supers =
        new HashSet<>(ElementUtils.getOverriddenMethods(method1, types));
    if (method1Supers.contains(method2)) {
      return true;
    }
    for (ExecutableElement method2Super : ElementUtils.getOverriddenMethods(method2, types)) {
      if (method2Super.equals(method1) || method1Supers.contains(method2Super)) {
        return true;
      }
    }
    // The delegate's class might inherit an implementation of a method of method1, from a class
    // that is not a subtype of the method's declaring type.  For example, `Impl extends Base
    // implements I`, and `Base.m()` implements `I.m()` in `Impl`.
    method1Supers.add(method1);
    for (TypeElement delegateClass : delegateClasses(delegateType)) {
      for (ExecutableElement method1Super : method1Supers) {
        TypeMirror superOwner = method1Super.getEnclosingElement().asType();
        if (TypesUtils.isErasedSubtype(delegateClass.asType(), superOwner, types)
            && elements.overrides(method2, method1Super, delegateClass)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns the classes and interfaces that a value of the given type is an instance of: the type's
   * element if it is a declared type, or the classes of the upper bound of a type variable or
   * wildcard, or the classes of each bound of an intersection type.
   *
   * @param type a type
   * @return the classes and interfaces that a value of the type is an instance of
   */
  private List<TypeElement> delegateClasses(TypeMirror type) {
    List<TypeElement> result = new ArrayList<>();
    addDelegateClasses(type, result);
    return result;
  }

  /**
   * Adds to {@code result} the classes and interfaces that a value of the given type is an instance
   * of. See {@link #delegateClasses}.
   *
   * @param type a type
   * @param result the list to which to add classes and interfaces
   */
  private void addDelegateClasses(TypeMirror type, List<TypeElement> result) {
    if (type instanceof DeclaredType declaredType) {
      result.add((TypeElement) declaredType.asElement());
    } else if (type instanceof TypeVariable typeVariable) {
      addDelegateClasses(typeVariable.getUpperBound(), result);
    } else if (type instanceof WildcardType wildcardType) {
      TypeMirror extendsBound = wildcardType.getExtendsBound();
      if (extendsBound != null) {
        addDelegateClasses(extendsBound, result);
      }
    } else if (type instanceof IntersectionType intersectionType) {
      for (TypeMirror bound : intersectionType.getBounds()) {
        addDelegateClasses(bound, result);
      }
    }
  }

  /**
   * Returns true if the arguments of the given method call are the formal parameters of the given
   * method declaration, in order.
   *
   * @param enclosingMethod a method declaration
   * @param delegatedMethodCall a method call that appears in the body of {@code enclosingMethod}
   * @return true if the call's arguments are the method's formal parameters, in order
   */
  private boolean argumentsAreFormalParameters(
      MethodTree enclosingMethod, MethodInvocationTree delegatedMethodCall) {
    List<? extends VariableTree> parameters = enclosingMethod.getParameters();
    List<? extends ExpressionTree> arguments = delegatedMethodCall.getArguments();
    if (parameters.size() != arguments.size()) {
      return false;
    }
    for (int i = 0; i < parameters.size(); i++) {
      VariableElement parameterElt = TreeUtils.elementFromDeclaration(parameters.get(i));
      // Require a reference to the parameter, not an expression such as an assignment `key = x`
      // whose element is the parameter.
      if (!(TreeUtils.withoutParens(arguments.get(i)) instanceof IdentifierTree argument)) {
        return false;
      }
      Element argumentElt = TreeUtils.elementFromUse(argument);
      if (parameterElt == null || !Objects.equals(parameterElt, argumentElt)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns all the fields of a class that have a {@link Delegate} annotation.
   *
   * @param tree a class
   * @return all the fields of a class that have a {@link Delegate} annotation
   */
  private List<VariableTree> getDelegateFields(ClassTree tree) {
    List<VariableTree> delegateFields = new ArrayList<>();
    for (VariableTree field : TreeUtils.fieldsFromClassTree(tree)) {
      List<AnnotationMirror> annosOnField =
          TreeUtils.annotationsFromTypeAnnotationTrees(field.getModifiers().getAnnotations());
      if (annosOnField.stream()
          .anyMatch(anno -> AnnotationUtils.areSameByName(anno, DELEGATE_NAME))) {
        delegateFields.add(field);
      }
    }
    return delegateFields;
  }

  /**
   * Returns the method call that constitutes the entirety of a method body: that is, the body
   * consists of exactly one statement, and that statement is a method call or is a return statement
   * whose expression is a method call, possibly parenthesized. Otherwise, returns null.
   *
   * @param tree a method body
   * @return the method call that is the entirety of the method body, or null
   */
  private @Nullable MethodInvocationTree getSoleMethodInvocation(BlockTree tree) {
    List<? extends StatementTree> stmts = tree.getStatements();
    if (stmts.size() != 1) {
      return null;
    }
    StatementTree stmt = stmts.get(0);
    ExpressionTree soleExpression;
    if (stmt instanceof ExpressionStatementTree expressionStatement) {
      soleExpression = expressionStatement.getExpression();
    } else if (stmt instanceof ReturnTree returnStatement) {
      soleExpression = returnStatement.getExpression();
      if (soleExpression == null) {
        return null;
      }
      soleExpression = TreeUtils.withoutParens(soleExpression);
    } else {
      return null;
    }
    if (soleExpression instanceof MethodInvocationTree methodInvocation) {
      return methodInvocation;
    }
    return null;
  }

  /**
   * Returns true if the given method body consists of exactly one statement, which throws a newly
   * constructed exception of the given class, as in {@code throw new
   * UnsupportedOperationException(...)}. Returns false for any other thrown expression, even one
   * whose static type is the given class, such as {@code throw (UnsupportedOperationException)
   * null}, which throws a {@code NullPointerException}.
   *
   * @param tree a method body
   * @param clazz a class of exception (usually {@link UnsupportedOperationException})
   * @return true if the body's only statement throws a newly constructed exception of the given
   *     class
   */
  private boolean throwsException(BlockTree tree, Class<?> clazz) {
    List<? extends StatementTree> stmts = tree.getStatements();
    if (stmts.size() != 1) {
      return false;
    }
    StatementTree soleStmt = stmts.get(0);
    if (!(soleStmt instanceof ThrowTree throwStmt)) {
      return false;
    }
    ExpressionTree thrown = TreeUtils.withoutParens(throwStmt.getExpression());
    // Compare by name, to avoid loading (and initializing) the thrown class.
    return thrown instanceof NewClassTree
        && TypesUtils.isDeclaredOfName(TreeUtils.typeOf(thrown), clazz.getCanonicalName());
  }
}
