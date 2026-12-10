package org.checkerframework.checker.randomsetseed;

import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.compilermsgs.qual.CompilerMessageKey;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.basetype.BaseTypeVisitor;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * The visitor for the {@link RandomSetSeedChecker}.
 *
 * <p>The framework's receiver check reports each call to {@code setSeed} whose receiver is not
 * {@code @SettableSeed}. This class adds checks of subclasses of {@link java.util.Random}, which
 * back the qualifier that a programmer writes on a constructor. A <em>settable constructor</em> is
 * one whose result is {@code @SettableSeed} or {@code @PolySettableSeed}. The result of a
 * polymorphic constructor is {@code @SettableSeed} at a call whose arguments are settable.
 *
 * <ul>
 *   <li>In a class that overrides {@code setSeed(long)}, a constructor's result type need not be a
 *       supertype of the result type of the {@code this()} or {@code super()} call within it. See
 *       {@link #checkThisOrSuperConstructorCall}.
 *   <li>In a class that has a settable constructor, an override of {@code setSeed(long)} must not
 *       contain {@code new UnsupportedOperationException(...)}.
 *   <li>In any other class, an override of {@code setSeed(long)} must not throw {@link
 *       UnsupportedOperationException} unconditionally. Each constructor of {@link
 *       java.util.Random} calls {@code setSeed}, so such an override would make each constructor of
 *       the class throw.
 *   <li>In a class that has a constructor whose {@code super()} call is {@code @MaybeSettableSeed},
 *       {@code super.setSeed(...)} and {@code super::setSeed} on a {@code @SettableSeed} receiver
 *       are errors.
 *   <li>An override of {@code setSeed(long)} must have a {@code @SettableSeed} receiver.
 * </ul>
 */
public class RandomSetSeedVisitor extends BaseTypeVisitor<RandomSetSeedAnnotatedTypeFactory> {

  /** The type {@code java.lang.UnsupportedOperationException}. */
  private final TypeMirror unsupportedOperationException;

  /**
   * A cache of the results of {@link #classFacts}. {@link #processClassTree} removes the entry for
   * each class after it visits the class.
   */
  private final IdentityHashMap<ClassTree, ClassFacts> classFactsCache = new IdentityHashMap<>();

  /**
   * Creates a RandomSetSeedVisitor.
   *
   * @param checker a checker that uses this visitor
   */
  public RandomSetSeedVisitor(BaseTypeChecker checker) {
    super(checker);
    unsupportedOperationException =
        TypesUtils.typeFromClass(UnsupportedOperationException.class, types, elements);
  }

  /**
   * Facts about a class declaration that the checks of this visitor use.
   *
   * @param setSeedOverrides a list of the class's declarations of methods that override {@code
   *     setSeed(long)}
   * @param hasSettableConstructor true if the class has a settable constructor: one whose result is
   *     {@code @SettableSeed} or {@code @PolySettableSeed}. Also true if the class is an anonymous
   *     subclass of a class whose declaration is {@code @SettableSeed}.
   * @param superSetSeedMightThrow true if some constructor of the class, settable or not, has a
   *     {@code super()} call whose result is {@code @MaybeSettableSeed}. Then, the superclass's
   *     {@code setSeed} might throw {@link UnsupportedOperationException} on an instance of the
   *     class or of a subclass, even if the instance is {@code @SettableSeed}.
   */
  private record ClassFacts(
      List<MethodTree> setSeedOverrides,
      boolean hasSettableConstructor,
      boolean superSetSeedMightThrow) {}

  /**
   * Returns facts about {@code classTree}.
   *
   * @param classTree a class declaration
   * @return facts about {@code classTree}
   */
  private ClassFacts classFacts(ClassTree classTree) {
    ClassFacts result = classFactsCache.get(classTree);
    if (result != null) {
      return result;
    }
    List<MethodTree> setSeedOverrides = new ArrayList<>();
    boolean hasSettableConstructor = false;
    boolean superSetSeedMightThrow = false;
    for (Tree member : classTree.getMembers()) {
      if (!(member instanceof MethodTree method)) {
        continue;
      }
      if (TreeUtils.isConstructor(method)) {
        AnnotatedTypeMirror constructorResult =
            atypeFactory.getAnnotatedType(method).getReturnType();
        if (!constructorResult.hasPrimaryAnnotation(atypeFactory.MAYBE_SETTABLE_SEED)) {
          hasSettableConstructor = true;
        }
        // A this() call leads to another constructor of the class, which this loop also examines.
        MethodInvocationTree call = TreeUtils.getExplicitConstructorCall(method);
        if (call == null
            || (TreeUtils.isSuperConstructorCall(call)
                && atypeFactory
                    .getAnnotatedType(call)
                    .hasPrimaryAnnotation(atypeFactory.MAYBE_SETTABLE_SEED))) {
          superSetSeedMightThrow = true;
        }
      } else {
        if (atypeFactory.isSetSeed(atypeFactory.getAnnotatedType(method).getElement())) {
          setSeedOverrides.add(method);
        }
      }
    }
    // A named subclass of a class whose declaration is @SettableSeed must be declared
    // @SettableSeed, so its constructors are settable. An anonymous subclass has no declaration to
    // annotate, but the type factory gives `this` a @SettableSeed type in the constructors of its
    // superclass, so treat it the same.
    TypeElement classElement =
        (TypeElement) atypeFactory.getAnnotatedType(classTree).getUnderlyingType().asElement();
    if (classElement.getNestingKind() == NestingKind.ANONYMOUS
        && atypeFactory.isDeclaredSettableSeed(classElement.getSuperclass())) {
      hasSettableConstructor = true;
    }
    result = new ClassFacts(setSeedOverrides, hasSettableConstructor, superSetSeedMightThrow);
    classFactsCache.put(classTree, result);
    return result;
  }

  /**
   * Returns facts about the class that encloses the tree that this visitor is visiting, or null if
   * there is none.
   *
   * @return facts about the enclosing class, or null
   */
  private @Nullable ClassFacts enclosingClassFacts() {
    ClassTree enclosingClass = TreePathUtil.enclosingClass(getCurrentPath());
    return enclosingClass == null ? null : classFacts(enclosingClass);
  }

  /**
   * Does nothing. The framework's version warns ({@code inconsistent.constructor.type}) about each
   * constructor whose result is not the top qualifier, because the framework cannot verify such a
   * claim. With this override, the checker trusts a settable constructor, and the other checks of
   * this class back that trust. None of the checks is complete; for example, a class can claim
   * {@code @SettableSeed} while its {@code setSeed} calls a helper method that throws {@link
   * UnsupportedOperationException}.
   */
  @Override
  protected void checkConstructorResult(
      AnnotatedExecutableType constructorType, ExecutableElement constructorElement) {}

  /**
   * Does nothing in a class that overrides {@code setSeed(long)}: the override replaces the
   * inherited implementation, so a settable constructor can call a {@code @MaybeSettableSeed}
   * superclass constructor. {@link #processClassTree} examines the override, and {@link
   * #checkSuperSetSeed} examines each use of {@code super.setSeed}. In every other class, issues an
   * {@code errorKey} error at {@code call} if the constructor's result type is not a supertype of
   * the result type of {@code call}, as the framework does.
   */
  @Override
  protected void checkThisOrSuperConstructorCall(
      MethodInvocationTree call, @CompilerMessageKey String errorKey) {
    ClassFacts facts = enclosingClassFacts();
    if (facts != null && !facts.setSeedOverrides().isEmpty()) {
      return;
    }
    super.checkThisOrSuperConstructorCall(call, errorKey);
  }

  /**
   * {@inheritDoc}
   *
   * <p>In addition, examines each override of {@code setSeed(long)} that the class declares for
   * {@code new UnsupportedOperationException(...)}, where the exception can be any subclass of
   * {@link UnsupportedOperationException}:
   *
   * <ul>
   *   <li>If the class has a settable constructor, issues a {@code setseed.throws.uoe} error at
   *       each one.
   *   <li>Otherwise, issues a {@code setseed.always.throws.uoe} error at each one in a leading
   *       statement of the override's body that is an expression statement, a variable declaration,
   *       or a {@code throw} statement. The override executes such a statement unconditionally.
   *       Each constructor of {@link java.util.Random} calls {@code setSeed}, so an override that
   *       throws unconditionally makes each constructor of the class throw. An override can throw
   *       conditionally, as {@code ThreadLocalRandom.setSeed} does once construction is complete.
   * </ul>
   *
   * <p>This check is a heuristic: it does not see an exception that a method called by {@code
   * setSeed} throws.
   */
  @Override
  public void processClassTree(ClassTree tree) {
    super.processClassTree(tree);
    ClassFacts facts = classFacts(tree);
    for (MethodTree setSeed : facts.setSeedOverrides()) {
      BlockTree body = setSeed.getBody();
      if (body == null) {
        continue;
      }
      if (facts.hasSettableConstructor()) {
        new ThrowUoeScanner("setseed.throws.uoe").scan(body, null);
      } else {
        ThrowUoeScanner scanner = new ThrowUoeScanner("setseed.always.throws.uoe");
        for (StatementTree statement : body.getStatements()) {
          if (!(statement instanceof ExpressionStatementTree
              || statement instanceof VariableTree
              || statement instanceof ThrowTree)) {
            break;
          }
          scanner.scan(statement, null);
        }
      }
    }
    classFactsCache.remove(tree);
  }

  /**
   * Issues an error at each {@code new UnsupportedOperationException(...)} that it scans, except
   * within a nested class or lambda expression. Any creation counts, not only one that is the
   * operand of a {@code throw} statement, so that the scanner also reports an exception that is
   * stored in a variable and thrown later.
   */
  private class ThrowUoeScanner extends TreeScanner<Void, Void> {

    /** The message key of the error that this scanner issues. */
    private final @CompilerMessageKey String messageKey;

    /**
     * Creates a ThrowUoeScanner.
     *
     * @param messageKey a message key of the error that this scanner issues
     */
    ThrowUoeScanner(@CompilerMessageKey String messageKey) {
      this.messageKey = messageKey;
    }

    @Override
    public Void visitNewClass(NewClassTree tree, Void p) {
      if (TypesUtils.isErasedSubtype(
          TreeUtils.typeOf(tree), unsupportedOperationException, types)) {
        checker.reportError(tree, messageKey);
      }
      return super.visitNewClass(tree, p);
    }

    @Override
    public Void visitClass(ClassTree tree, Void p) {
      // A nested class's code does not run as part of setSeed.
      return null;
    }

    @Override
    public Void visitLambdaExpression(LambdaExpressionTree tree, Void p) {
      // A lambda expression's body does not run as part of setSeed, unless something calls it.
      return null;
    }
  }

  /**
   * {@inheritDoc}
   *
   * <p>In addition, issues a {@code super.setseed} error at a call {@code super.setSeed(...)} or
   * {@code C.super.setSeed(...)}, as {@link #checkSuperSetSeed} describes.
   */
  @Override
  public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
    if (tree.getMethodSelect() instanceof MemberSelectTree select
        && isSuper(select.getExpression())
        && atypeFactory.isSetSeed(TreeUtils.elementFromUse(tree))) {
      checkSuperSetSeed(
          tree,
          select.getExpression(),
          atypeFactory.getAnnotatedType(select.getExpression()),
          true);
    }
    return super.visitMethodInvocation(tree, p);
  }

  /**
   * {@inheritDoc}
   *
   * <p>In addition, issues a {@code super.setseed} error at a method reference {@code
   * super::setSeed} or {@code C.super::setSeed}, as {@link #checkSuperSetSeed} describes.
   */
  @Override
  public Void visitMemberReference(MemberReferenceTree tree, Void p) {
    ExpressionTree qualifier = tree.getQualifierExpression();
    if (isSuper(qualifier) && atypeFactory.isSetSeed(TreeUtils.elementFromUse(tree))) {
      checkSuperSetSeed(tree, qualifier, atypeFactory.getAnnotatedType(qualifier), false);
    }
    return super.visitMemberReference(tree, p);
  }

  /**
   * Issues a {@code super.setseed} error at {@code tree}, a use of the superclass's {@code
   * setSeed(long)}, if {@code superType} is {@code @SettableSeed} and the class whose superclass
   * {@code superExpression} refers to has a constructor whose {@code super()} call has an
   * unsettable result, one that is {@code @MaybeSettableSeed}. In such a class, the superclass's
   * {@code setSeed} might throw {@link UnsupportedOperationException}, but the framework's receiver
   * check accepts the use. If {@code superType} is not {@code @SettableSeed}, the framework's
   * receiver check reports the use.
   *
   * <p>If {@code exemptDirectlyInSetSeed} is true, this method issues no error at a use directly
   * within an override of {@code setSeed(long)}, outside any lambda expression, in a class that has
   * no settable constructor. That override runs on a {@code @SettableSeed} instance only if a
   * subclass's {@code setSeed} calls {@code super.setSeed}, and this method examines that call.
   *
   * @param tree a call {@code super.setSeed(...)} or a method reference {@code super::setSeed}
   * @param superExpression the {@code super} or {@code C.super} in {@code tree}
   * @param superType the type of {@code superExpression}
   * @param exemptDirectlyInSetSeed true if a use directly within an override of {@code setSeed} in
   *     a class with no settable constructor is permitted. A method reference can escape the
   *     override, so it is not permitted.
   */
  private void checkSuperSetSeed(
      Tree tree,
      ExpressionTree superExpression,
      AnnotatedTypeMirror superType,
      boolean exemptDirectlyInSetSeed) {
    if (!superType.hasPrimaryAnnotation(atypeFactory.SETTABLE_SEED)) {
      return;
    }
    ClassTree classTree = classOfSuper(superExpression);
    if (classTree == null) {
      return;
    }
    ClassFacts facts = classFacts(classTree);
    if (!facts.superSetSeedMightThrow()) {
      return;
    }
    if (exemptDirectlyInSetSeed && !facts.hasSettableConstructor()) {
      Tree enclosing = TreePathUtil.enclosingMethodOrLambda(getCurrentPath());
      if (enclosing instanceof MethodTree method && facts.setSeedOverrides().contains(method)) {
        return;
      }
    }
    checker.reportError(tree, "super.setseed");
  }

  /**
   * Returns true if {@code tree} is {@code super} or {@code C.super}.
   *
   * @param tree an expression
   * @return true if {@code tree} is {@code super} or {@code C.super}
   */
  private static boolean isSuper(ExpressionTree tree) {
    tree = TreeUtils.withoutParens(tree);
    if (tree instanceof IdentifierTree id) {
      return id.getName().contentEquals("super");
    }
    return tree instanceof MemberSelectTree ms && ms.getIdentifier().contentEquals("super");
  }

  /**
   * Returns the declaration of the class whose superclass {@code superExpression} refers to: the
   * innermost enclosing class for {@code super}, and the enclosing class {@code C} for {@code
   * C.super}. Returns null if no enclosing class is {@code C}, as when {@code C} is an interface
   * that the enclosing class implements.
   *
   * @param superExpression a {@code super} or {@code C.super} expression within the tree that this
   *     visitor is visiting
   * @return the declaration of the class whose superclass {@code superExpression} refers to, or
   *     null
   */
  private @Nullable ClassTree classOfSuper(ExpressionTree superExpression) {
    superExpression = TreeUtils.withoutParens(superExpression);
    Element named =
        superExpression instanceof MemberSelectTree ms
            ? TreeUtils.elementFromUse(ms.getExpression())
            : null;
    for (TreePath path = getCurrentPath(); path != null; path = path.getParentPath()) {
      if (path.getLeaf() instanceof ClassTree classTree
          && (named == null
              || Objects.equals(named, TreeUtils.elementFromDeclaration(classTree)))) {
        return classTree;
      }
    }
    return null;
  }

  /**
   * {@inheritDoc}
   *
   * <p>In addition, if the framework's override checks pass, issues an {@code override.receiver}
   * error at an override of {@code setSeed(long)} whose receiver is not {@code @SettableSeed} if
   * the receiver of the overridden method is {@code @SettableSeed}, and returns false.
   *
   * <p>The framework's override rule permits an override to weaken its receiver's qualifier. For
   * {@code setSeed}, that would permit a call to the override on a {@code @MaybeSettableSeed}
   * receiver, and the override might throw {@link UnsupportedOperationException}. The type factory
   * gives a {@code @SettableSeed} receiver to each override whose receiver is not explicitly
   * annotated, so this check reports only an explicit annotation.
   */
  @Override
  protected boolean checkOverride(
      MethodTree overriderTree,
      AnnotatedExecutableType overriderMethodType,
      AnnotatedDeclaredType overriderType,
      AnnotatedExecutableType overriddenMethodType,
      AnnotatedDeclaredType overriddenType) {
    if (!super.checkOverride(
        overriderTree, overriderMethodType, overriderType, overriddenMethodType, overriddenType)) {
      return false;
    }
    if (!atypeFactory.isSetSeed(overriderMethodType.getElement())) {
      return true;
    }
    AnnotatedDeclaredType overriderReceiver = overriderMethodType.getReceiverType();
    AnnotatedDeclaredType overriddenReceiver = overriddenMethodType.getReceiverType();
    if (overriderReceiver == null || overriddenReceiver == null) {
      return true;
    }
    if (overriddenReceiver.hasPrimaryAnnotation(atypeFactory.SETTABLE_SEED)
        && !overriderReceiver.hasPrimaryAnnotation(atypeFactory.SETTABLE_SEED)) {
      FoundRequired pair = FoundRequired.of(overriderReceiver, overriddenReceiver);
      checker.reportError(
          overriderTree,
          "override.receiver",
          pair.found,
          pair.required,
          overriderType,
          overriderMethodType,
          overriddenType,
          overriddenMethodType);
      return false;
    }
    return true;
  }
}
