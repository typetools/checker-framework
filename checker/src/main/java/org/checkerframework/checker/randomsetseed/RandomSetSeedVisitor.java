package org.checkerframework.checker.randomsetseed;

import com.sun.source.tree.ClassTree;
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
import java.util.IdentityHashMap;
import java.util.List;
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
 *   <li>In a class that has a settable constructor whose {@code this()} or {@code super()} call is
 *       {@code @MaybeSettableSeed}, a call {@code super.setSeed(...)} is an error.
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
   * @param checker the checker that uses this visitor
   */
  public RandomSetSeedVisitor(BaseTypeChecker checker) {
    super(checker);
    unsupportedOperationException =
        TypesUtils.typeFromClass(UnsupportedOperationException.class, types, elements);
  }

  /**
   * Facts about a class declaration that the checks of this visitor use.
   *
   * @param setSeedOverrides the declarations of methods that override {@code setSeed(long)}
   * @param hasSettableConstructor true if the class has a settable constructor: one whose result is
   *     {@code @SettableSeed} or {@code @PolySettableSeed}. Also true if the class is an anonymous
   *     subclass of a class whose declaration is {@code @SettableSeed}.
   * @param reliesOnRelaxation true if some settable constructor of the class has a {@code this()}
   *     or {@code super()} call whose result is {@code @MaybeSettableSeed}
   */
  private record ClassFacts(
      List<MethodTree> setSeedOverrides,
      boolean hasSettableConstructor,
      boolean reliesOnRelaxation) {}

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
    boolean reliesOnRelaxation = false;
    for (Tree member : classTree.getMembers()) {
      if (!(member instanceof MethodTree method)) {
        continue;
      }
      if (TreeUtils.isConstructor(method)) {
        AnnotatedTypeMirror constructorResult =
            atypeFactory.getAnnotatedType(method).getReturnType();
        if (!constructorResult.hasPrimaryAnnotation(atypeFactory.MAYBE_SETTABLE_SEED)) {
          hasSettableConstructor = true;
          MethodInvocationTree call = TreeUtils.getExplicitConstructorCall(method);
          if (call == null
              || atypeFactory
                  .getAnnotatedType(call)
                  .hasPrimaryAnnotation(atypeFactory.MAYBE_SETTABLE_SEED)) {
            reliesOnRelaxation = true;
          }
        }
      } else {
        ExecutableElement element = TreeUtils.elementFromDeclaration(method);
        if (atypeFactory.isSetSeed(element)) {
          setSeedOverrides.add(method);
        }
      }
    }
    // A named subclass of a class whose declaration is @SettableSeed must be declared
    // @SettableSeed, so its constructors are settable. An anonymous subclass has no declaration to
    // annotate, but the type factory gives `this` a @SettableSeed type in the constructors of its
    // superclass, so treat it the same.
    TypeElement classElement = TreeUtils.elementFromDeclaration(classTree);
    if (classElement.getNestingKind() == NestingKind.ANONYMOUS
        && atypeFactory.isDeclaredSettableSeed(classElement.getSuperclass())) {
      hasSettableConstructor = true;
    }
    result = new ClassFacts(setSeedOverrides, hasSettableConstructor, reliesOnRelaxation);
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
   * #visitMethodInvocation} examines each call {@code super.setSeed(...)}. In every other class,
   * issues an {@code errorKey} error at {@code call} if the constructor's result type is not a
   * supertype of the result type of {@code call}, as the framework does.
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
   * <p>In addition, if the class has a settable constructor, issues a {@code setseed.throws.uoe}
   * error at each {@code new UnsupportedOperationException(...)} in an override of {@code
   * setSeed(long)} that the class declares. The exception can be any subclass of {@link
   * UnsupportedOperationException}. This check is a heuristic: it does not see an exception that a
   * method called by {@code setSeed} throws.
   */
  @Override
  public void processClassTree(ClassTree tree) {
    super.processClassTree(tree);
    ClassFacts facts = classFacts(tree);
    if (facts.hasSettableConstructor()) {
      for (MethodTree setSeed : facts.setSeedOverrides()) {
        if (setSeed.getBody() != null) {
          new ThrowUoeScanner().scan(setSeed.getBody(), null);
        }
      }
    }
    classFactsCache.remove(tree);
  }

  /**
   * Issues a {@code setseed.throws.uoe} error at each {@code new
   * UnsupportedOperationException(...)} that it scans, except within a nested class or lambda
   * expression. Any creation counts, not only one that is the operand of a {@code throw} statement,
   * so that the scanner also reports an exception that is stored in a variable and thrown later.
   */
  private class ThrowUoeScanner extends TreeScanner<Void, Void> {

    /** Creates a ThrowUoeScanner. */
    ThrowUoeScanner() {}

    @Override
    public Void visitNewClass(NewClassTree tree, Void p) {
      if (TypesUtils.isErasedSubtype(
          TreeUtils.typeOf(tree), unsupportedOperationException, types)) {
        checker.reportError(tree, "setseed.throws.uoe");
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
   * <p>In addition, issues a {@code super.setseed} error at a call {@code super.setSeed(...)} in a
   * class that has a settable constructor whose {@code this()} or {@code super()} call has a
   * {@code @MaybeSettableSeed} result. In such a class, the superclass's {@code setSeed} might
   * throw {@link UnsupportedOperationException}, but the framework's receiver check accepts the
   * call whenever the enclosing method's receiver is {@code @SettableSeed}.
   */
  @Override
  public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
    if (isSuperMethodCall(tree) && atypeFactory.isSetSeed(TreeUtils.elementFromUse(tree))) {
      ClassFacts facts = enclosingClassFacts();
      if (facts != null && facts.reliesOnRelaxation()) {
        checker.reportError(tree, "super.setseed");
      }
    }
    return super.visitMethodInvocation(tree, p);
  }

  /**
   * Returns true if {@code tree} is a call {@code super.m(...)} or {@code C.super.m(...)}.
   *
   * @param tree a method invocation
   * @return true if {@code tree} calls a method on {@code super}
   */
  private static boolean isSuperMethodCall(MethodInvocationTree tree) {
    if (!(tree.getMethodSelect() instanceof MemberSelectTree select)) {
      return false;
    }
    ExpressionTree receiver = TreeUtils.withoutParens(select.getExpression());
    if (receiver instanceof IdentifierTree id) {
      return id.getName().contentEquals("super");
    }
    return receiver instanceof MemberSelectTree ms && ms.getIdentifier().contentEquals("super");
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
