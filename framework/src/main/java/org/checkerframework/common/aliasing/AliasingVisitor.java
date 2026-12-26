package org.checkerframework.common.aliasing;

import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import java.util.List;
import java.util.function.Predicate;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import org.checkerframework.checker.compilermsgs.qual.CompilerMessageKey;
import org.checkerframework.common.aliasing.qual.LeakedToResult;
import org.checkerframework.common.aliasing.qual.NonLeaked;
import org.checkerframework.common.aliasing.qual.Unique;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.basetype.BaseTypeVisitor;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.SwitchExpressionScanner;
import org.checkerframework.javacutil.SwitchExpressionScanner.FunctionalSwitchExpressionScanner;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * This visitor ensures that every constructor whose result is annotated as {@code @Unique} does not
 * leak aliases.
 *
 * <p>TODO: Implement {@literal @}NonLeaked and {@literal @}LeakedToResult verifications:
 *
 * <p>{@literal @}NonLeaked: When a method declaration has a parameter annotated as
 * {@literal @}NonLeaked, the method body must not leak a reference to that parameter.
 *
 * <p>{@literal @}LeakedToResult: When a method declaration has a parameter annotated as
 * {@literal @}LeakedToResult, the method body must not leak a reference to that parameter, except
 * at the method return statements.
 *
 * <p>Both of the checks above are similar to the @Unique check that is implemented in this visitor.
 */
public class AliasingVisitor extends BaseTypeVisitor<AliasingAnnotatedTypeFactory> {

  public AliasingVisitor(BaseTypeChecker checker) {
    super(checker);
  }

  /**
   * Checks that if a method call is being invoked inside a constructor with result type
   * {@code @Unique}, it must not leak the "this" reference. There are 3 ways to make sure that this
   * is not happening:
   *
   * <ol>
   *   <li>No argument of the method call can evaluate to {@code this}.
   *   <li>An argument of the method call can evaluate to {@code this}, but the respective parameter
   *       is annotated as {@literal @}NonLeaked.
   *   <li>An argument of the method call can evaluate to {@code this}, but the respective parameter
   *       is annotated as {@literal @}LeakedToResult AND the result of the method call is not being
   *       stored (the method call is a statement).
   * </ol>
   *
   * The private method {@code isUniqueCheck} handles cases 2 and 3.
   */
  @Override
  public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
    // The check only needs to be done for constructors with result type
    // @Unique. We also want to avoid visiting the <init> method.
    if (isInUniqueConstructor()) {
      if (TreeUtils.isSuperConstructorCall(tree)) {
        // Check if a call to super() might create an alias: that
        // happens when the parent's respective constructor is not @Unique.
        AnnotatedTypeMirror superResult = atypeFactory.getAnnotatedType(tree);
        if (!superResult.hasPrimaryAnnotation(Unique.class)) {
          checker.reportError(tree, "unique.leaked");
        }
      } else {
        // TODO: Currently the type of "this" doesn't always return the type of the
        // constructor result, therefore we need this "else" block. Once constructors are
        // implemented correctly we could remove that code below, since the type of "this"
        // in a @Unique constructor will be @Unique.
        Tree parent = getCurrentPath().getParentPath().getLeaf();
        boolean parentIsStatement = parent instanceof ExpressionStatementTree;
        ExecutableElement methodElement = TreeUtils.elementFromUse(tree);
        AnnotatedExecutableType annotatedType = atypeFactory.getAnnotatedType(methodElement);
        List<? extends ExpressionTree> args = tree.getArguments();
        // For a varargs call whose trailing arguments are passed individually, each of those
        // arguments corresponds to the component type of the varargs parameter.  The same is true
        // of each argument of a call to a signature polymorphic method, such as
        // `MethodHandle.invokeExact`, but javac does not apply the method in variable-arity mode.
        // Use the declared parameter types rather than those of `methodFromUse`, in which a type
        // argument such as `@NonLeaked Object` might have replaced a type variable.
        List<AnnotatedTypeMirror> paramTypes =
            ElementUtils.isSignaturePolymorphic(methodElement)
                ? AnnotatedTypes.parameterTypesForCfgArguments(annotatedType, args.size())
                : AnnotatedTypes.adaptParameters(atypeFactory, annotatedType, args, tree);
        assert args.size() == paramTypes.size()
            : "Number of arguments in"
                + " the method call "
                + tree
                + " is different from the "
                + "number of parameters for the method declaration: "
                + methodElement.getSimpleName();
        for (int i = 0; i < args.size(); i++) {
          // Here we are traversing the arguments of the method call.
          // For every argument we check if it can evaluate to "this".
          if (canEvaluateToThis(args.get(i))) {
            // If it can evaluate to "this", there is still hope that
            // it is not being leaked (2. and 3. from the javadoc).
            AnnotatedTypeMirror paramType = paramTypes.get(i);
            boolean hasNonLeaked = paramType.hasPrimaryAnnotation(NonLeaked.class);
            boolean hasLeakedToResult = paramType.hasPrimaryAnnotation(LeakedToResult.class);
            isUniqueCheck(tree, parentIsStatement, hasNonLeaked, hasLeakedToResult);
          } else {
            // Not possible to leak reference here (case 1. from the javadoc).
          }
        }

        // Now, doing the same as above for the receiver parameter
        AnnotatedDeclaredType receiverType = annotatedType.getReceiverType();
        if (receiverType != null) {
          boolean hasNonLeaked = receiverType.hasPrimaryAnnotation(NonLeaked.class);
          boolean hasLeakedToResult = receiverType.hasPrimaryAnnotation(LeakedToResult.class);
          isUniqueCheck(tree, parentIsStatement, hasNonLeaked, hasLeakedToResult);
        }
      }
    }
    return super.visitMethodInvocation(tree, p);
  }

  /**
   * Possibly issues a "unique.leaked" error.
   *
   * @param tree a method invocation
   * @param parentIsStatement true if the parent of {@code tree} is a statement
   * @param hasNonLeaked true if the formal parameter (possibly the receiver) to which {@code this}
   *     is passed has a {@code @NonLeaked} annotation
   * @param hasLeakedToResult true if the formal parameter (possibly the receiver) to which {@code
   *     this} is passed has a {@code @LeakedToResult} annotation
   */
  private void isUniqueCheck(
      MethodInvocationTree tree,
      boolean parentIsStatement,
      boolean hasNonLeaked,
      boolean hasLeakedToResult) {
    if (hasNonLeaked || (hasLeakedToResult && parentIsStatement)) {
      // Not leaked according to cases 2. and 3. from the javadoc of
      // visitMethodInvocation.
    } else {
      // May be leaked, raise warning.
      checker.reportError(tree, "unique.leaked");
    }
  }

  // TODO: Merge that code in commonAssignmentCheck(AnnotatedTypeMirror varType, ExpressionTree
  // valueExp, String errorKey, boolean isLocalVariableAssignment), because the method below
  // isn't called for pseudo-assignments, but the mentioned one is. The issue of copy-pasting the
  // code from this method to the other one is that a declaration such as: List<@Unique Object>
  // will raise a unique.leaked warning, as there is a pseudo-assignment from @Unique to a
  // @MaybeAliased object, if the @Unique annotation is not in the stubfile.  TODO: Change the
  // documentation in BaseTypeVisitor to point out that this isn't called for pseudo-assignments.
  @Override
  protected boolean commonAssignmentCheck(
      Tree varTree,
      ExpressionTree valueExp,
      @CompilerMessageKey String errorKey,
      Object... extraArgs) {
    boolean result = super.commonAssignmentCheck(varTree, valueExp, errorKey, extraArgs);
    if (valueExp instanceof ConditionalExpressionTree) {
      // The superclass method has already called this method on each branch.
      return result;
    }
    if (atypeFactory.getAnnotatedTypeLhs(varTree).getKind().isPrimitive()) {
      // The value is unboxed, so no reference escapes.
      return result;
    }
    if (isInUniqueConstructor() && canEvaluateToThis(valueExp)) {
      // If an assignment occurs inside a constructor with result type @Unique, it will
      // invalidate the @Unique property by using the "this" reference.
      checker.reportError(valueExp, "unique.leaked");
      result = false;
    } else if (canBeLeaked(valueExp)) {
      checker.reportError(valueExp, "unique.leaked");
      result = false;
    }
    return result;
  }

  @Override
  protected boolean commonAssignmentCheck(
      AnnotatedTypeMirror varType,
      ExpressionTree valueTree,
      @CompilerMessageKey String errorKey,
      Object... extraArgs) {

    if (shouldSkipUses(valueTree)) {
      return true;
    }
    boolean result = super.commonAssignmentCheck(varType, valueTree, errorKey, extraArgs);

    // If we are visiting a pseudo-assignment, visitorLeafKind is either
    // Tree.Kind.NEW_CLASS or Tree.Kind.METHOD_INVOCATION.
    TreePath path = getCurrentPath();
    if (path == null) {
      return result;
    }
    Tree.Kind visitorLeafKind = path.getLeaf().getKind();

    if (visitorLeafKind == Tree.Kind.NEW_CLASS || visitorLeafKind == Tree.Kind.METHOD_INVOCATION) {
      // Handling pseudo-assignments.  A value passed to a primitive parameter is unboxed, so no
      // reference escapes.
      if (!varType.getKind().isPrimitive() && canBeLeaked(valueTree)) {
        Tree.Kind parentKind = getCurrentPath().getParentPath().getLeaf().getKind();

        if (!varType.hasPrimaryAnnotation(NonLeaked.class)
            && !(varType.hasPrimaryAnnotation(LeakedToResult.class)
                && parentKind == Tree.Kind.EXPRESSION_STATEMENT)) {
          checker.reportError(valueTree, "unique.leaked");
          result = false;
        }
      }
    }
    return result;
  }

  @Override
  public Void visitThrow(ThrowTree tree, Void p) {
    // throw is also an escape mechanism. If an expression of type
    // @Unique is thrown, it is not @Unique anymore.
    ExpressionTree exp = tree.getExpression();
    if (canBeLeaked(exp)) {
      checker.reportError(exp, "unique.leaked");
    }
    return super.visitThrow(tree, p);
  }

  @Override
  public Void visitVariable(VariableTree tree, Void p) {
    // Component types are not allowed to have the @Unique annotation.
    AnnotatedTypeMirror varType = atypeFactory.getAnnotatedType(tree);
    VariableElement elt = TreeUtils.elementFromDeclaration(tree);
    if (elt.getKind().isField() && varType.hasExplicitAnnotation(Unique.class)) {
      checker.reportError(tree, "unique.location.forbidden");
    } else if (tree.getType() != null) {
      // VariableTree#getType returns null for binding variables from a
      // DeconstructionPatternTree.
      if (tree.getType() instanceof ArrayTypeTree) {
        AnnotatedArrayType arrayType = (AnnotatedArrayType) varType;
        if (arrayType.getComponentType().hasPrimaryAnnotation(Unique.class)) {
          checker.reportError(tree, "unique.location.forbidden");
        }
      } else if (tree.getType() instanceof ParameterizedTypeTree) {
        AnnotatedDeclaredType declaredType = (AnnotatedDeclaredType) varType;
        for (AnnotatedTypeMirror atm : declaredType.getTypeArguments()) {
          if (atm.hasPrimaryAnnotation(Unique.class)) {
            checker.reportError(tree, "unique.location.forbidden");
          }
        }
      }
    }
    return super.visitVariable(tree, p);
  }

  @Override
  public Void visitNewArray(NewArrayTree tree, Void p) {
    List<? extends ExpressionTree> initializers = tree.getInitializers();
    // An initializer of an array whose component type is primitive is unboxed, so no reference
    // escapes.
    boolean componentIsPrimitive =
        ((ArrayType) TreeUtils.typeOf(tree)).getComponentType().getKind().isPrimitive();
    if (initializers != null && !initializers.isEmpty() && !componentIsPrimitive) {
      for (ExpressionTree exp : initializers) {
        if (canBeLeaked(exp)) {
          checker.reportError(exp, "unique.leaked");
        }
      }
    }
    return super.visitNewArray(tree, p);
  }

  @Override
  protected void checkConstructorResult(
      AnnotatedExecutableType constructorType, ExecutableElement constructorElement) {
    // @Unique is verified, so don't check this.
    AnnotatedTypeMirror returnType = constructorType.getReturnType();
    if (returnType.hasPrimaryAnnotation(atypeFactory.UNIQUE)) {
      return;
    }

    // Don't issue warnings about @LeakedToResult or (implicit) @MaybeLeaked on constructor
    // results.
    if (!returnType.hasPrimaryAnnotation(atypeFactory.NON_LEAKED)) {
      constructorType = constructorType.shallowCopy();
      constructorType.shallowCopyReturnType();
      returnType = constructorType.getReturnType();
      returnType.replaceAnnotation(atypeFactory.NON_LEAKED);
    }

    super.checkConstructorResult(constructorType, constructorElement);
  }

  @Override
  protected void checkThisOrSuperConstructorCall(
      MethodInvocationTree superCall, @CompilerMessageKey String errorKey) {
    if (isInUniqueConstructor()) {
      // Check if a call to super() might create an alias: that
      // happens when the parent's respective constructor is not @Unique.
      AnnotatedTypeMirror superResult = atypeFactory.getAnnotatedType(superCall);
      if (!superResult.hasPrimaryAnnotation(Unique.class)) {
        checker.reportError(superCall, "unique.leaked");
      }
    }
  }

  /**
   * Returns true if leaking the value of {@code exp} can alias the {@code @Unique} reference that
   * {@code exp} evaluates to.
   *
   * <p>For a switch expression or a conditional expression, this method returns false if the
   * expression's type is primitive (so any reference-typed result is unboxed); otherwise, it
   * returns true if it returns true for any of the result expressions.
   *
   * <p>For any other expression, this method returns true if {@code exp} is neither a method
   * invocation nor a new class expression (possibly beneath casts) and the type of {@code exp} is
   * {@code @Unique}: either the declaration of the class of that type has a {@code @Unique}
   * annotation, or that type has an explicit {@code @Unique} annotation and {@code exp} is not a
   * use of a variable whose type is not written in source code.
   *
   * @param exp an expression whose value might be leaked
   * @return true if leaking the value of {@code exp} can alias the {@code @Unique} reference that
   *     {@code exp} evaluates to
   */
  private boolean canBeLeaked(ExpressionTree exp) {
    return isTrueForSomeResult(
        exp,
        result -> {
          AnnotatedTypeMirror type = atypeFactory.getAnnotatedType(result);
          // A reference cast does not create an alias, so look through casts to determine whether
          // the value is freshly created.
          ExpressionTree uncast = TreeUtils.withoutParensOrCasts(result);
          boolean isMethodInvocation = uncast instanceof MethodInvocationTree;
          boolean isNewClass = uncast instanceof NewClassTree;
          boolean isUniqueType =
              isUniqueClass(type)
                  || (type.hasExplicitAnnotation(Unique.class)
                      && !isUseOfVariableWithInferredType(result));
          return isUniqueType && !isMethodInvocation && !isNewClass;
        });
  }

  /**
   * Returns true if {@code exp} can evaluate to the object that the enclosing constructor is
   * constructing, via {@code this} or a qualified {@code C.this} where {@code C} is the class of
   * the constructor. A qualified {@code Outer.this} that refers to an enclosing instance is a
   * different object, so this method returns false for it.
   *
   * <p>This method first removes any parentheses that enclose {@code exp}. For a switch expression
   * or a conditional expression, this method returns true if it returns true for any of the result
   * expressions. For a cast to a reference type, this method returns true if it returns true for
   * the operand of the cast, because a cast of a reference does not change which object the
   * reference refers to. For a cast to a primitive type, this method returns false, because the
   * operand is unboxed, so no reference escapes.
   *
   * @param exp an expression
   * @return true if {@code exp} can evaluate to the object that the enclosing constructor is
   *     constructing
   */
  private boolean canEvaluateToThis(ExpressionTree exp) {
    MethodTree enclosingMethod = TreePathUtil.enclosingMethod(getCurrentPath());
    if (enclosingMethod == null || !TreeUtils.isConstructor(enclosingMethod)) {
      return false;
    }
    ExecutableElement constructor = TreeUtils.elementFromDeclaration(enclosingMethod);
    if (constructor == null) {
      return false;
    }
    return canEvaluateToThis(exp, constructor.getEnclosingElement());
  }

  /**
   * Returns true if {@code exp} can evaluate to {@code this} or {@code C.this}, where {@code C} is
   * {@code constructedClass}. See {@link #canEvaluateToThis(ExpressionTree)}.
   *
   * @param exp an expression
   * @param constructedClass the class whose instance is under construction
   * @return true if {@code exp} can evaluate to an instance of {@code constructedClass} via {@code
   *     this} or {@code C.this}
   */
  private boolean canEvaluateToThis(ExpressionTree exp, Element constructedClass) {
    return isTrueForSomeResult(
        exp,
        result -> {
          if (result instanceof TypeCastTree castTree) {
            return !TreeUtils.typeOf(castTree).getKind().isPrimitive()
                && canEvaluateToThis(castTree.getExpression(), constructedClass);
          }
          if (!TreeUtils.isExplicitThisDereference(result)) {
            return false;
          }
          TypeElement thisClass = TypesUtils.getTypeElement(TreeUtils.typeOf(result));
          return thisClass != null && constructedClass.equals(thisClass);
        });
  }

  /**
   * Returns true if {@code predicate} holds for some result expression of {@code exp}.
   *
   * <p>This method first removes any parentheses that enclose {@code exp}. For a switch expression,
   * it recurses on each expression that the switch expression yields. For a conditional expression,
   * it recurses on both branches. Any other expression is itself a result expression, as {@code x}
   * is in {@code b ? (x) : y}, and this method applies {@code predicate} to it.
   *
   * @param exp an expression
   * @param predicate a test of a result expression, which is never a parenthesized expression, a
   *     switch expression, or a conditional expression
   * @return true if {@code predicate} holds for some result expression of {@code exp}
   */
  private static boolean isTrueForSomeResult(
      ExpressionTree exp, Predicate<ExpressionTree> predicate) {
    ExpressionTree unparenthesized = TreeUtils.withoutParens(exp);
    if ((unparenthesized instanceof SwitchExpressionTree
            || unparenthesized instanceof ConditionalExpressionTree)
        && TreeUtils.typeOf(unparenthesized).getKind().isPrimitive()) {
      // The result is unboxed, so no reference escapes.
      return false;
    }
    if (unparenthesized instanceof SwitchExpressionTree switchTree) {
      SwitchExpressionScanner<Boolean, Void> scanner =
          new FunctionalSwitchExpressionScanner<>(
              (resultTree, unused) -> isTrueForSomeResult(resultTree, predicate),
              (b1, b2) -> Boolean.TRUE.equals(b1) || Boolean.TRUE.equals(b2));
      return Boolean.TRUE.equals(scanner.scanSwitchExpression(switchTree, null));
    } else if (unparenthesized instanceof ConditionalExpressionTree condTree) {
      return isTrueForSomeResult(condTree.getTrueExpression(), predicate)
          || isTrueForSomeResult(condTree.getFalseExpression(), predicate);
    }
    return predicate.test(unparenthesized);
  }

  /**
   * Returns true if {@code exp} is a use of a variable whose type is not written in source code,
   * such as {@code f} after {@code var f = create();}. The type of such a use can carry annotations
   * that are not written in source code; see {@link TreeUtils#isVariableTypeInferred}.
   *
   * <p>The type of an implicitly typed lambda parameter comes from the parameter type of the
   * functional interface method. If that method declares the parameter type as {@code @Unique},
   * then the lambda parameter is not such a variable. Otherwise, the lambda parameter is such a
   * variable, as is {@code x} in {@code list.forEach(x -> ...)}, where {@code list} has type {@code
   * List<@Unique StringBuilder>}.
   *
   * <p>An assignment expression such as {@code sb = create()} is treated like a use of its
   * left-hand side, because the type of an assignment expression is the type of its left-hand side.
   *
   * @param exp an expression
   * @return true if {@code exp} is a use of a variable whose type is not written in source code
   */
  private boolean isUseOfVariableWithInferredType(Tree exp) {
    if (!(exp instanceof ExpressionTree expTree)) {
      return false;
    }
    expTree = TreeUtils.withoutParens(expTree);
    while (expTree instanceof AssignmentTree assignTree) {
      expTree = TreeUtils.withoutParens(assignTree.getVariable());
    }
    if (!(expTree instanceof IdentifierTree identTree)) {
      return false;
    }
    Tree decl = atypeFactory.declarationFromElement(TreeUtils.elementFromUse(identTree));
    if (!(decl instanceof VariableTree)) {
      return false;
    }
    // `getPath` returns null for a declaration in another compilation unit. Such a declaration
    // declares a field, whose type is written in source code.
    TreePath declPath = atypeFactory.getPath(decl);
    if (declPath == null) {
      return false;
    }
    if (!TreeUtils.isVariableTypeInferred(declPath)) {
      return false;
    }
    // An annotation on the declared parameter type of the functional interface method is written
    // in source code. An annotation on a type argument, such as `T` in `Consumer<T>`, might be
    // copied from a type that javac infers. The Aliasing Checker forbids `@Unique` on a type
    // argument that is written in source code.
    TreePath parentPath = declPath.getParentPath();
    if (parentPath != null && parentPath.getLeaf() instanceof LambdaExpressionTree lambdaTree) {
      ExecutableElement function =
          TreeUtils.findFunction(lambdaTree, checker.getProcessingEnvironment());
      int index = lambdaTree.getParameters().indexOf(decl);
      VariableElement functionParam = function.getParameters().get(index);
      return !atypeFactory.fromElement(functionParam).hasExplicitAnnotation(Unique.class);
    }
    return true;
  }

  /**
   * Returns true if the class declaration for annotated type {@code type} has annotation
   * {@code @Unique}.
   *
   * @param type the annotated type whose class must be checked
   * @return true if the class is unique and false otherwise
   */
  private boolean isUniqueClass(AnnotatedTypeMirror type) {
    Element el = types.asElement(type.getUnderlyingType());
    if (el == null) {
      return false;
    }
    AnnotationMirrorSet annoMirrors = atypeFactory.getDeclAnnotations(el);
    if (annoMirrors == null) {
      return false;
    }
    if (atypeFactory.containsSameByClass(annoMirrors, Unique.class)) {
      return true;
    }
    return false;
  }

  /**
   * Returns true if the enclosing method is a constructor whose return type is annotated as
   * {@code @Unique}.
   *
   * @return true if the enclosing method is a constructor whose return type is annotated as
   *     {@code @Unique}
   */
  private boolean isInUniqueConstructor() {
    MethodTree enclosingMethod = TreePathUtil.enclosingMethod(getCurrentPath());
    if (enclosingMethod == null) {
      return false; // No enclosing method.
    }
    return TreeUtils.isConstructor(enclosingMethod)
        && atypeFactory
            .getAnnotatedType(enclosingMethod)
            .getReturnType()
            .hasPrimaryAnnotation(Unique.class);
  }
}
