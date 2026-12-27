package org.checkerframework.common.basetype;

import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.tools.javac.code.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.util.Types;
import org.checkerframework.checker.compilermsgs.qual.CompilerMessageKey;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.basetype.BaseTypeVisitor.FoundRequired;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.util.PurityKind;
import org.checkerframework.dataflow.util.PurityUtils;
import org.checkerframework.framework.source.DiagMessage;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeFormatter;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.DefaultAnnotatedTypeFormatter;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.Contract;
import org.checkerframework.framework.util.Contract.ConditionalPostcondition;
import org.checkerframework.framework.util.Contract.Postcondition;
import org.checkerframework.framework.util.Contract.Precondition;
import org.checkerframework.framework.util.ContractsFromMethod;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationFormatter;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TreeUtils.MemberReferenceKind;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.ArrayMap;
import org.plumelib.util.ArraySet;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.IPair;

/**
 * Class to perform method override and method reference checks.
 *
 * <p>Method references are checked similarly to method overrides, with the method reference viewed
 * as overriding the functional interface's method.
 *
 * <p>Checks that an overriding method's return type, parameter types, and receiver type are correct
 * with respect to the annotations on the overridden method's return type, parameter types, and
 * receiver type.
 *
 * <p>Furthermore, any contracts on the method must satisfy behavioral subtyping, that is,
 * postconditions must be at least as strong as the postcondition on the superclass, and
 * preconditions must be at most as strong as the condition on the superclass.
 *
 * <p>This method returns the result of the check, but also emits error messages as a side effect.
 */
public class OverrideChecker {

  /**
   * Formats an annotated type without its qualifiers. A purity message does not depend on the
   * qualifiers, and without them, the message is the same for every checker of a compound checker,
   * so {@link BaseTypeChecker#reportErrorOnce} reports it once.
   */
  private static final AnnotatedTypeFormatter UNQUALIFIED_TYPE_FORMATTER =
      new UnqualifiedTypeFormatter();

  /**
   * A formatter that prints an annotated type without its qualifiers and without any other text
   * that differs among the checkers of a compound checker. For example, it prints a captured type
   * variable as "capture" rather than as "capture#01".
   */
  private static class UnqualifiedTypeFormatter extends DefaultAnnotatedTypeFormatter {

    /** Creates an UnqualifiedTypeFormatter. */
    UnqualifiedTypeFormatter() {
      super(new UnqualifiedFormattingVisitor());
    }

    /**
     * A visitor that prints an annotated type without its qualifiers and without any other text
     * that differs among the checkers of a compound checker.
     */
    private static class UnqualifiedFormattingVisitor extends FormattingVisitor {

      /** Creates an UnqualifiedFormattingVisitor. */
      UnqualifiedFormattingVisitor() {
        super(
            new AnnotationFormatter() {
              @Override
              public String formatAnnotationString(
                  Collection<? extends AnnotationMirror> annos, boolean printInvisible) {
                return "";
              }

              @Override
              public String formatAnnotationMirror(AnnotationMirror anno) {
                return "";
              }
            },
            false,
            false);
      }

      @Override
      protected String formatCapturedTypeVariableName(TypeVariable capturedType) {
        // Each checker's type factory creates its own captured type variables, so the number in a
        // name such as "capture#01" differs among the checkers of a compound checker.
        return "capture";
      }
    }
  }

  /** The visitor that uses this to check overrides and method references. */
  protected final BaseTypeVisitor<?> visitor;

  /** The type utilities. */
  private final Types types;

  /**
   * The declaration of an overriding method. Or, it could be a method reference that is being
   * passed to a method.
   */
  protected final Tree overriderTree;

  /** True if {@link #overriderTree} is a MEMBER_REFERENCE. */
  protected final boolean isMethodReference;

  /** The type of the overriding method. */
  protected final AnnotatedExecutableType overrider;

  /** The subtype that declares the overriding method. */
  protected final AnnotatedTypeMirror overriderType;

  /** The type of the overridden method. */
  protected final AnnotatedExecutableType overridden;

  /** The supertype that declares the overridden method. */
  protected final AnnotatedDeclaredType overriddenType;

  /** The return type of the overridden method. */
  protected final AnnotatedTypeMirror overriddenReturnType;

  /** The return type of the overriding method. */
  protected final AnnotatedTypeMirror overriderReturnType;

  /**
   * A mapping from each type variable of the overriding method to the corresponding type variable
   * of the overridden method; null if the two methods have no corresponding type variables, and
   * also null for every method reference.
   *
   * <p>Substituting according to this mapping expresses a type from the overriding method's
   * signature in terms of the overridden method's type variables, which is what makes the two
   * signatures comparable. See {@link #adaptToOverridden}.
   *
   * <p>This mapping is null for a method reference. No mapping is possible: the overrider is the
   * invocation type of the method reference's compile-time declaration, whose type variables, when
   * any remain, do not correspond to the functional interface method's type variables.
   */
  protected final @Nullable Map<TypeVariable, AnnotatedTypeMirror> typeVarMapping;

  /**
   * Creates an OverrideChecker.
   *
   * <p>Notice that the return types are passed in separately. This is to support some types of
   * method references where the overrider's return type is not the appropriate type to check.
   *
   * @param visitor the visitor that uses this to check overrides and method references
   * @param overriderTree the AST node of the overriding method or method reference
   * @param overrider the type of the overriding method
   * @param overriderType the type enclosing the overrider method, usually an AnnotatedDeclaredType;
   *     for method references, it might be something else
   * @param overriderReturnType the return type of the overriding method
   * @param overridden the type of the overridden method
   * @param overriddenType the declared type enclosing the overridden method
   * @param overriddenReturnType the return type of the overridden method
   */
  public OverrideChecker(
      BaseTypeVisitor<?> visitor,
      Tree overriderTree,
      AnnotatedExecutableType overrider,
      AnnotatedTypeMirror overriderType,
      AnnotatedTypeMirror overriderReturnType,
      AnnotatedExecutableType overridden,
      AnnotatedDeclaredType overriddenType,
      AnnotatedTypeMirror overriddenReturnType) {

    this.visitor = visitor;
    this.types = visitor.getTypeFactory().getProcessingEnv().getTypeUtils();
    this.overriderTree = overriderTree;
    this.overrider = overrider;
    this.overriderType = overriderType;
    this.overriderReturnType = overriderReturnType;
    this.overridden = overridden;
    this.overriddenType = overriddenType;
    this.overriddenReturnType = overriddenReturnType;

    this.isMethodReference = overriderTree instanceof MemberReferenceTree;
    this.typeVarMapping = createTypeVarMapping(isMethodReference, overrider, overridden);
  }

  /**
   * Returns a mapping from each type variable of the overriding method to the corresponding type
   * variable of the overridden method, or null if the two methods have no corresponding type
   * variables. Always returns null for a method reference; see {@link #typeVarMapping}.
   *
   * @param isMethodReference true if the overrider is a method reference
   * @param overrider the type of the overriding method
   * @param overridden the type of the overridden method
   * @return a mapping from the overriding method's type variables to the overridden method's, or
   *     null
   */
  private static @Nullable Map<TypeVariable, AnnotatedTypeMirror> createTypeVarMapping(
      boolean isMethodReference,
      AnnotatedExecutableType overrider,
      AnnotatedExecutableType overridden) {
    if (isMethodReference) {
      return null;
    }
    List<AnnotatedTypeVariable> overriderTypeVars = overrider.getTypeVariables();
    List<AnnotatedTypeVariable> overriddenTypeVars = overridden.getTypeVariables();
    if (overriderTypeVars.isEmpty() || overriderTypeVars.size() != overriddenTypeVars.size()) {
      return null;
    }
    Map<TypeVariable, AnnotatedTypeMirror> result =
        ArrayMap.newArrayMapOrHashMap(overriderTypeVars.size());
    for (int i = 0; i < overriderTypeVars.size(); i++) {
      result.put(overriderTypeVars.get(i).getUnderlyingType(), overriddenTypeVars.get(i).asUse());
    }
    return result;
  }

  /**
   * Expresses a type from the overriding method's signature in terms of the overridden method's
   * type variables, by replacing each use of a type variable of the overriding method by the
   * corresponding type variable of the overridden method.
   *
   * <p>Both methods are instantiated with the same type arguments at every call site, so this
   * substitution loses no information. It permits the ordinary subtyping rules for two uses of the
   * same type variable to be applied to the two methods' signatures.
   *
   * @param type a type that might contain uses of the overriding method's type variables
   * @return {@code type}, expressed in terms of the overridden method's type variables
   */
  protected AnnotatedTypeMirror adaptToOverridden(AnnotatedTypeMirror type) {
    if (typeVarMapping == null || !containsAnyTypeVariable(type, typeVarMapping.keySet())) {
      return type;
    }
    return visitor.atypeFactory.getTypeVarSubstitutor().substitute(typeVarMapping, type);
  }

  /**
   * Returns true if the given type contains a use of any of the given type variables. This is
   * cheaper than substitution, which copies the type even when it substitutes nothing.
   *
   * @param type a type
   * @param typeVars type variables
   * @return true if {@code type} contains a use of any of {@code typeVars}
   */
  private boolean containsAnyTypeVariable(
      AnnotatedTypeMirror type, Collection<? extends TypeVariable> typeVars) {
    Type underlying = (Type) type.getUnderlyingType();
    for (TypeVariable typeVar : typeVars) {
      if (underlying.contains((Type) typeVar)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Performs the check.
   *
   * @return true if the override is allowed
   */
  public boolean checkOverride() {
    if (visitor.checker.shouldSkipUses(overriddenType.getUnderlyingType().asElement())) {
      return true;
    }

    boolean result = checkTypeParameterBounds();
    result &= checkReturn();
    result &= checkParameters();
    if (isMethodReference) {
      result &= checkMemberReferenceReceivers();
      checkMethodReferencePurity();
    } else {
      result &= checkReceiverOverride();
    }
    checkPreAndPostConditions();
    checkSideEffectsOnly();

    return result;
  }

  /**
   * Checks that the referenced method is at least as pure as the functional interface method that
   * the method reference implements.
   *
   * <p>Only a method reference needs this check. A method that overrides another one inherits its
   * purity annotations, and is checked by {@link BaseTypeVisitor#checkPurityAnnotations}.
   *
   * <p>Under {@code -Ainfer}, reports no error. {@link BaseTypeVisitor#inferMethodReferencePurity}
   * instead uses the method reference to infer the purity of the functional interface method.
   */
  private void checkMethodReferencePurity() {
    // Do not report errors while inferring.  The purity annotations on the functional interface
    // method may have been written by inference, which has not yet taken this method reference
    // into account.  The annotations are checked when the inference output is type-checked.
    if (!visitor.checkPurityAnnotations || visitor.infer) {
      return;
    }
    EnumSet<PurityKind> superPurity =
        PurityUtils.getPurityKinds(visitor.atypeFactory, overridden.getElement());
    // Apply the command-line assumptions to the referenced method, so that a method reference is
    // treated like a lambda whose body calls the referenced method.  Like such a call, a
    // side-effect-free referenced method that returns void is deterministic.
    EnumSet<PurityKind> subPurity =
        visitor.implementationPurityKinds((MemberReferenceTree) overriderTree);
    if (!subPurity.containsAll(superPurity)) {
      visitor.checker.reportErrorOnce(
          overriderTree,
          "purity.methodref",
          UNQUALIFIED_TYPE_FORMATTER.format(overriderType),
          BaseTypeVisitor.purityKindsToString(subPurity),
          UNQUALIFIED_TYPE_FORMATTER.format(overrider),
          UNQUALIFIED_TYPE_FORMATTER.format(overriddenType),
          BaseTypeVisitor.purityKindsToString(superPurity),
          UNQUALIFIED_TYPE_FORMATTER.format(overridden));
    }
  }

  /**
   * Checks that an override side-effects no more than the overridden method's
   * {@code @SideEffectsOnly} annotation permits.
   *
   * <p>This check is necessary for soundness. A call site is checked against the
   * {@code @SideEffectsOnly} annotation of the method that the call statically resolves to, but the
   * call might execute an override of that method. Without this check, the override's extra side
   * effects would be invisible at every call whose receiver is statically of the supertype.
   *
   * <p>The check also reports a method that overrides methods in two supertypes with incompatible
   * {@code @SideEffectsOnly} annotations, even if the method writes no annotation of its own: such
   * a method inherits the union of what the supertypes permit, which is more than either one of
   * them permits. See {@code AnnotatedTypeFactory.getSideEffectsOnlyExpressionMap}.
   *
   * <p>Like the check of a method body against its own {@code @SideEffectsOnly} annotation ({@link
   * BaseTypeVisitor#checkSideEffectsOnlyAnnotation}), this runs only when {@code
   * -AcheckPurityAnnotations} itself is supplied, not merely {@code -AsuggestPureMethods} or {@code
   * -Ainfer}.
   */
  private void checkSideEffectsOnly() {
    if (!visitor.checkPurityAnnotationsOption) {
      return;
    }
    if (isMethodReference) {
      // TODO: Check a method reference against the `@SideEffectsOnly` annotation of the
      // functional interface method.  The two annotations are written in unrelated scopes:  the
      // referenced method's formal parameters do not correspond to the interface method's when
      // the receiver of the reference stands for the interface method's first parameter.
      // Comparing them requires viewpoint adaptation that this check does not perform.
      return;
    }
    Map<ExecutableElement, List<String>> overriddenExpressionStrings =
        visitor.atypeFactory.getSideEffectsOnlyExpressionMap(overridden.getElement());
    if (overriddenExpressionStrings == null) {
      // The overridden method has no `@SideEffectsOnly` annotation, so it permits every side
      // effect that the overriding method might have.  (If the overridden method is
      // `@SideEffectFree` or `@Pure`, the overriding method inherits that annotation, and
      // `BaseTypeVisitor.checkPurityAnnotations` checks the overriding method against it.)
      return;
    }
    ExecutableElement overriderElement = overrider.getElement();
    if (PurityUtils.isSideEffectFree(visitor.atypeFactory, overriderElement)) {
      // The overriding method side-effects nothing, which is no more than any
      // `@SideEffectsOnly` annotation permits.
      return;
    }
    // `this` is an instance of the overriding method's class.
    TypeMirror thisType = overriderType.getUnderlyingType();
    List<JavaExpression> parsedPermitted =
        parseSideEffectsOnly(overriddenExpressionStrings, thisType);
    if (parsedPermitted == null) {
      // An expression of the overridden method's annotation cannot be parsed, so what that
      // method permits is unknown.  The parse error is reported at its declaration and at every
      // call of it.
      return;
    }
    Map<ExecutableElement, List<String>> overriderExpressionStrings =
        visitor.atypeFactory.getSideEffectsOnlyExpressionMap(overriderElement);
    // The overriding and overridden methods have the same receiver, so `super.f` in one method's
    // annotation is the same location as `this.f` in the other's.  Rewriting `super` to `this`
    // makes them comparable.  But a `ThisReference` does not record whether it is the method's own
    // receiver or an enclosing instance such as `Outer.this`, and the rewriting would make
    // `super.f` equal to `Outer.this.f`.  So, if an annotation names an enclosing instance, do not
    // rewrite.
    boolean rewriteSuper =
        !namesEnclosingInstance(overriddenExpressionStrings)
            && (overriderExpressionStrings == null
                || !namesEnclosingInstance(overriderExpressionStrings));
    // In a final class, `super.m()` and `this.m()` are the same call if the class does not
    // override `m`.
    TypeElement overriderClass = ElementUtils.enclosingTypeElement(overriderElement);
    if (rewriteSuper) {
      parsedPermitted =
          CollectionsP.mapList(
              e -> normalizeSuper(e, overriderClass, visitor.atypeFactory), parsedPermitted);
    }
    // This method canonicalizes both methods' expressions as at a call site, so that, for example,
    // `this.box()` in the overridden method's annotation equals `this.box()` in the overriding
    // method's annotation, even if the overriding method's class overrides `box()`.
    Map<IPair<ExecutableElement, TypeElement>, ExecutableElement> representatives = new HashMap<>();
    List<JavaExpression> permitted =
        CollectionsP.mapList(
            e ->
                DisallowedSideEffects.canonicalize(
                    e, thisType, visitor.atypeFactory, representatives),
            parsedPermitted);
    if (overriderExpressionStrings == null) {
      // The overriding method promises nothing, so it may side-effect more than is permitted.
      reportSideEffectsOnlyOverride(null, overriddenExpressionStrings, null);
      return;
    }

    for (Map.Entry<ExecutableElement, List<String>> entry : overriderExpressionStrings.entrySet()) {
      // The method whose `@SideEffectsOnly` annotation contains the expressions.  It is the
      // overriding method, unless that method inherits the annotation.
      ExecutableElement declaringMethod = entry.getKey();
      for (String exprString : entry.getValue()) {
        JavaExpression expr;
        try {
          // An expression is parsed in the scope of the method that declares it, which is not
          // necessarily the scope of the overriding method.
          expr = StringToJavaExpression.atMethodDecl(exprString, declaringMethod, visitor.checker);
        } catch (JavaExpressionParseException ex) {
          // The parse error is reported at the declaration that writes the expression.
          continue;
        }
        expr = thisAsInstanceOf(expr, declaringMethod, thisType);
        if (rewriteSuper) {
          // It is normalized as the permitted expressions are.
          expr = normalizeSuper(expr, overriderClass, visitor.atypeFactory);
        }
        expr =
            DisallowedSideEffects.canonicalize(
                expr, thisType, visitor.atypeFactory, representatives);
        if (!isPermittedSideEffect(expr, permitted)) {
          reportSideEffectsOnlyOverride(
              overriderExpressionStrings, overriddenExpressionStrings, exprString);
        }
      }
    }
  }

  /**
   * Returns true if side-effecting {@code expr} is permitted by the {@code @SideEffectsOnly}
   * expressions {@code permitted}: {@code expr} is {@linkplain
   * JavaExpression#isDefinitelyReachedThrough definitely reached through} them.
   *
   * @param expr an expression that a method might side-effect
   * @param permitted the expressions that the method is permitted to side-effect
   * @return true if side-effecting {@code expr} is permitted
   */
  private boolean isPermittedSideEffect(JavaExpression expr, List<JavaExpression> permitted) {
    return expr.isDefinitelyReachedThrough(visitor.atypeFactory, permitted);
  }

  /**
   * Returns {@code expr}, with each {@link org.checkerframework.dataflow.expression.ThisReference}
   * that denotes {@code this} given type {@code thisType}. See {@link
   * DisallowedSideEffects#thisAsInstanceOf}.
   *
   * @param expr an expression written in the annotation of {@code declaringMethod}
   * @param declaringMethod the method whose {@code @SideEffectsOnly} annotation contains {@code
   *     expr}
   * @param thisType the type of the object that {@code this} denotes
   * @return {@code expr}, with each reference to {@code this} given type {@code thisType}
   */
  private static JavaExpression thisAsInstanceOf(
      JavaExpression expr, ExecutableElement declaringMethod, TypeMirror thisType) {
    TypeElement declaringClass = ElementUtils.enclosingTypeElement(declaringMethod);
    if (declaringClass == null) {
      return expr;
    }
    return DisallowedSideEffects.thisAsInstanceOf(expr, declaringClass, thisType);
  }

  /**
   * Parses the given {@code @SideEffectsOnly} expressions, each in the scope of the method that
   * declares it. Returns null if any of them cannot be parsed.
   *
   * <p>Two expressions that are written in different methods' annotations are comparable to one
   * another, because {@link JavaExpression#syntacticEquals} compares a formal parameter by its
   * index and a field by its element, neither of which depends on the scope.
   *
   * <p>Each {@link org.checkerframework.dataflow.expression.ThisReference} in the result that
   * denotes {@code this} has type {@code thisType}; see {@link #thisAsInstanceOf}.
   *
   * @param expressionStrings {@code @SideEffectsOnly} expressions, indexed by the method whose
   *     declaration contains them
   * @param thisType the type of the object that {@code this} denotes
   * @return the parsed expressions, or null if any of them cannot be parsed
   */
  private @Nullable List<JavaExpression> parseSideEffectsOnly(
      Map<ExecutableElement, List<String>> expressionStrings, TypeMirror thisType) {
    List<JavaExpression> result = new ArrayList<>(expressionStrings.size());
    for (Map.Entry<ExecutableElement, List<String>> entry : expressionStrings.entrySet()) {
      ExecutableElement declaringMethod = entry.getKey();
      for (String exprString : entry.getValue()) {
        try {
          result.add(
              thisAsInstanceOf(
                  StringToJavaExpression.atMethodDecl(exprString, declaringMethod, visitor.checker),
                  declaringMethod,
                  thisType));
        } catch (JavaExpressionParseException ex) {
          return null;
        }
      }
    }
    return result;
  }

  /**
   * Returns {@code expr} with {@code super} replaced by {@code this}, as {@link
   * JavaExpression#superToThis} does, and with {@code super.m()} also replaced by {@code this.m()}
   * if {@code thisClass} is final and does not override {@code m}.
   *
   * @param expr an expression from a {@code @SideEffectsOnly} annotation
   * @param thisClass the class of {@code this}, or null if it is unknown
   * @param atypeFactory the type factory
   * @return {@code expr} with uses of {@code super} replaced as described above
   */
  private static JavaExpression normalizeSuper(
      JavaExpression expr, @Nullable TypeElement thisClass, AnnotatedTypeFactory atypeFactory) {
    JavaExpression result = JavaExpression.superToThis(expr);
    if (thisClass != null) {
      result = DisallowedSideEffects.superCallsToThisInFinalClass(result, thisClass, atypeFactory);
    }
    return result;
  }

  /**
   * Returns true if one of the given {@code @SideEffectsOnly} expressions contains a {@link
   * ThisReference} that might denote an enclosing instance, such as {@code Outer.this}, rather than
   * the receiver of the method whose annotation contains the expression. An expression that cannot
   * be parsed is ignored.
   *
   * @param expressionStrings {@code @SideEffectsOnly} expressions, indexed by the method whose
   *     declaration contains them
   * @return true if one of the expressions might name an enclosing instance
   */
  private boolean namesEnclosingInstance(Map<ExecutableElement, List<String>> expressionStrings) {
    for (Map.Entry<ExecutableElement, List<String>> entry : expressionStrings.entrySet()) {
      ExecutableElement declaringMethod = entry.getKey();
      TypeElement declaringClass = ElementUtils.enclosingTypeElement(declaringMethod);
      if (declaringClass == null) {
        continue;
      }
      TypeMirror declaringClassType = declaringClass.asType();
      for (String exprString : entry.getValue()) {
        JavaExpression expr;
        try {
          expr = StringToJavaExpression.atMethodDecl(exprString, declaringMethod, visitor.checker);
        } catch (JavaExpressionParseException ex) {
          continue;
        }
        boolean[] found = {false};
        new JavaExpressionScanner<Void>() {
          @Override
          protected Void visitThisReference(ThisReference thisExpr, Void unused) {
            if (DisallowedSideEffects.isPossiblyEnclosingInstance(
                thisExpr.getType(), declaringClassType)) {
              found[0] = true;
            }
            return null;
          }
        }.scan(expr, null);
        if (found[0]) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Reports that the overriding method might side-effect more than the overridden method permits.
   *
   * @param overriderExpressionStrings the {@code @SideEffectsOnly} expressions that apply to the
   *     overriding method, or null if none does
   * @param overriddenExpressionStrings the {@code @SideEffectsOnly} expressions that apply to the
   *     overridden method
   * @param exprString the overriding method's expression that the overridden method does not
   *     permit, or null if the overriding method has no {@code @SideEffectsOnly} annotation
   */
  private void reportSideEffectsOnlyOverride(
      @Nullable Map<ExecutableElement, List<String>> overriderExpressionStrings,
      Map<ExecutableElement, List<String>> overriddenExpressionStrings,
      @Nullable String exprString) {
    visitor.checker.reportErrorOnce(
        overriderTree,
        "purity.sideeffectsonly.overriding",
        UNQUALIFIED_TYPE_FORMATTER.format(overriderType),
        sideEffectsOnlyToString(overriderExpressionStrings),
        UNQUALIFIED_TYPE_FORMATTER.format(overrider),
        UNQUALIFIED_TYPE_FORMATTER.format(overriddenType),
        sideEffectsOnlyToString(overriddenExpressionStrings),
        UNQUALIFIED_TYPE_FORMATTER.format(overridden),
        exprString == null ? "arbitrary expressions" : "\"" + exprString + "\"");
  }

  /**
   * Formats {@code @SideEffectsOnly} expressions for a diagnostic message, as the annotation that a
   * user writes rather than as the map that represents them.
   *
   * @param expressionStrings {@code @SideEffectsOnly} expressions, indexed by the method whose
   *     declaration contains them; or null if no {@code @SideEffectsOnly} annotation applies
   * @return the annotation corresponding to {@code expressionStrings}
   */
  private String sideEffectsOnlyToString(
      @Nullable Map<ExecutableElement, List<String>> expressionStrings) {
    if (expressionStrings == null) {
      return "(no side effect annotation)";
    }
    StringJoiner result = new StringJoiner(", ", "@SideEffectsOnly({", "})");
    for (List<String> expressions : expressionStrings.values()) {
      for (String expression : expressions) {
        result.add("\"" + expression + "\"");
      }
    }
    return result.toString();
  }

  /**
   * Checks that overrides obey behavioral subtyping, that is, postconditions must be at least as
   * strong as the postcondition on the superclass, and preconditions must be at most as strong as
   * the condition on the superclass.
   */
  private void checkPreAndPostConditions() {
    String msgKey = isMethodReference ? "methodref" : "override";
    if (isMethodReference) {
      // TODO: Support postconditions and method references.
      // The parse context always expects instance methods, but method references can be
      // static.
      return;
    }

    ContractsFromMethod contractsUtils = visitor.atypeFactory.getContractsFromMethod();

    // Check preconditions
    Set<Precondition> superPre = contractsUtils.getPreconditions(overridden.getElement());
    Set<Precondition> subPre = contractsUtils.getPreconditions(overrider.getElement());
    Set<LocalizedContract> superPre2 = parseAndLocalizeContracts(superPre, overridden);
    Set<LocalizedContract> subPre2 = parseAndLocalizeContracts(subPre, overrider);
    @SuppressWarnings("compilermessages")
    @CompilerMessageKey String premsg = "contracts.precondition." + msgKey;
    checkContractsSubset(overriderType, overriddenType, subPre2, superPre2, premsg);

    // Check postconditions
    Set<Postcondition> superPost = contractsUtils.getPostconditions(overridden.getElement());
    Set<Postcondition> subPost = contractsUtils.getPostconditions(overrider.getElement());
    Set<LocalizedContract> superPost2 = parseAndLocalizeContracts(superPost, overridden);
    Set<LocalizedContract> subPost2 = parseAndLocalizeContracts(subPost, overrider);
    @SuppressWarnings("compilermessages")
    @CompilerMessageKey String postmsg = "contracts.postcondition." + msgKey;
    checkContractsSubset(overriderType, overriddenType, superPost2, subPost2, postmsg);

    // Check conditional postconditions
    Set<ConditionalPostcondition> superCPost =
        contractsUtils.getConditionalPostconditions(overridden.getElement());
    Set<ConditionalPostcondition> subCPost =
        contractsUtils.getConditionalPostconditions(overrider.getElement());
    // consider only 'true' postconditions
    Set<Postcondition> superCPostTrue = filterConditionalPostconditions(superCPost, true);
    Set<Postcondition> subCPostTrue = filterConditionalPostconditions(subCPost, true);
    Set<LocalizedContract> superCPostTrue2 = parseAndLocalizeContracts(superCPostTrue, overridden);
    Set<LocalizedContract> subCPostTrue2 = parseAndLocalizeContracts(subCPostTrue, overrider);
    @SuppressWarnings("compilermessages")
    @CompilerMessageKey String posttruemsg = "contracts.conditional.postcondition.true." + msgKey;
    checkContractsSubset(
        overriderType, overriddenType, superCPostTrue2, subCPostTrue2, posttruemsg);

    // consider only 'false' postconditions
    Set<Postcondition> superCPostFalse = filterConditionalPostconditions(superCPost, false);
    Set<Postcondition> subCPostFalse = filterConditionalPostconditions(subCPost, false);
    Set<LocalizedContract> superCPostFalse2 =
        parseAndLocalizeContracts(superCPostFalse, overridden);
    Set<LocalizedContract> subCPostFalse2 = parseAndLocalizeContracts(subCPostFalse, overrider);
    @SuppressWarnings("compilermessages")
    @CompilerMessageKey String postfalsemsg = "contracts.conditional.postcondition.false." + msgKey;
    checkContractsSubset(
        overriderType, overriddenType, superCPostFalse2, subCPostFalse2, postfalsemsg);
  }

  /**
   * Issues a "methodref.receiver" or "methodref.receiver.bound" error if the receiver for the
   * method reference does not satisfy overriding rules.
   *
   * @return true if the override is legal
   */
  private boolean checkMemberReferenceReceivers() {
    if (overriderType.getKind() == TypeKind.ARRAY) {
      // Assume the receiver for all method on arrays are @Top.
      // This simplifies some logic because an AnnotatedExecutableType for an array method
      // (ie String[]::clone) has a receiver of "Array." The UNBOUND check would then
      // have to compare "Array" to "String[]".
      return true;
    }
    MemberReferenceTree memberTree = (MemberReferenceTree) overriderTree;
    MemberReferenceKind methodRefKind =
        MemberReferenceKind.getMemberReferenceKind((MemberReferenceTree) overriderTree);
    // These act like a traditional override
    if (methodRefKind == MemberReferenceKind.UNBOUND) {
      AnnotatedTypeMirror overriderReceiver = overrider.getReceiverType();
      assert overriderReceiver != null
          : "@AssumeAssertion(nullness): an unbound method reference refers to an instance method";
      AnnotatedTypeMirror overriddenReceiver = overridden.getParameterTypes().get(0);
      boolean success = visitor.typeHierarchy.isSubtype(overriddenReceiver, overriderReceiver);
      if (!success) {
        visitor.checker.reportError(
            overriderTree,
            "methodref.receiver",
            overriderReceiver,
            overriddenReceiver,
            overriderType,
            overrider,
            overriddenType,
            overridden);
      }
      return success;
    }

    // The rest act like method invocations
    AnnotatedTypeMirror receiverDecl;
    AnnotatedTypeMirror receiverArg;
    switch (methodRefKind) {
      case UNBOUND:
        throw new BugInCF("Case UNBOUND should already be handled.");
      case SUPER:
        receiverDecl = overrider.getReceiverType();
        receiverArg = visitor.atypeFactory.getAnnotatedType(memberTree.getQualifierExpression());

        AnnotatedTypeMirror selfType = visitor.atypeFactory.getSelfType(memberTree);
        assert selfType != null
            : "@AssumeAssertion(nullness): a method reference that uses super is within a class";
        receiverArg.replaceAnnotations(selfType.getPrimaryAnnotations());
        break;
      case BOUND:
        receiverDecl = overrider.getReceiverType();
        receiverArg = overriderType;
        break;
      case IMPLICIT_INNER:
        // JLS 15.13.1 "It is a compile-time error if the method reference expression is
        // of the form ClassType :: [TypeArguments] new and a compile-time error would
        // occur when determining an enclosing instance for ClassType as specified in
        // 15.9.2 (treating the method reference expression as if it were an unqualified
        // class instance creation expression)."

        // So a member reference can only refer to an inner class constructor if a type
        // that encloses the inner class can be found. So either "this" is that
        // enclosing type or "this" has an enclosing type that is that type.
        receiverDecl = overrider.getReceiverType();
        receiverArg = visitor.atypeFactory.getSelfType(memberTree);
        assert receiverDecl != null && receiverArg != null
            : "@AssumeAssertion(nullness): an inner class constructor has a receiver, and its"
                + " method reference is within a class";
        while (!TypesUtils.isErasedSubtype(
            receiverArg.getUnderlyingType(), receiverDecl.getUnderlyingType(), types)) {
          receiverArg = ((AnnotatedDeclaredType) receiverArg).getEnclosingType();
          assert receiverArg != null
              : "@AssumeAssertion(nullness): JLS 15.13.1 requires an enclosing type to exist";
        }

        break;
      case TOPLEVEL:
      case STATIC:
      case ARRAY_CTOR:
      default:
        // Intentional fallthrough
        // These don't have receivers
        return true;
    }
    assert receiverDecl != null
        : "@AssumeAssertion(nullness): each remaining kind refers to a method with a receiver";

    boolean success = visitor.typeHierarchy.isSubtype(receiverArg, receiverDecl);
    if (!success) {
      visitor.checker.reportError(
          overriderTree,
          "methodref.receiver.bound",
          receiverArg,
          receiverDecl,
          receiverArg,
          overriderType,
          overrider);
    }

    return success;
  }

  /**
   * Issues an "override.receiver" error if the receiver override is not valid.
   *
   * @return true if the override is legal
   */
  protected boolean checkReceiverOverride() {
    AnnotatedDeclaredType overriderReceiver = overrider.getReceiverType();
    AnnotatedDeclaredType overriddenReceiver = overridden.getReceiverType();
    assert overriderReceiver != null && overriddenReceiver != null
        : "@AssumeAssertion(nullness): only an instance method overrides another method";
    // Check the receiver type.
    // Just check primary annotations rather than using `isSubtype()`.  `isSubtype()` requires its
    // arguments to be actual subtypes with respect to the JLS, but an overrider receiver is not a
    // subtype of the overridden receiver.
    if (!visitor.typeHierarchy.isSubtypeShallowEffective(overriddenReceiver, overriderReceiver)) {
      AnnotationMirrorSet declaredAnnos =
          visitor.atypeFactory.getTypeDeclarationBounds(overriderType.getUnderlyingType());
      // The type of an object is no higher than its upper bound. If the receiver is
      // annotated with the upper bound qualifiers, and that is a subtype of the type in the
      // supertype, then the override is safe.
      if (visitor.typeHierarchy.equalsShallowEffective(overriderReceiver, declaredAnnos)
          && visitor.typeHierarchy.isSubtypeShallowEffective(
              overriderReceiver, overriddenReceiver)) {
        return true;
      }
      FoundRequired pair = FoundRequired.of(overriderReceiver, overriddenReceiver);
      visitor.checker.reportError(
          overriderTree,
          "override.receiver",
          pair.found,
          pair.required,
          overriderType,
          overrider,
          overriddenType,
          overridden);
      return false;
    }
    return true;
  }

  /**
   * Issues an error if a type parameter of the overriding method has bounds that do not contain the
   * bounds of the corresponding type parameter of the overridden method.
   *
   * <p>Nothing is checked if the overridden method is unchecked code that receives conservative
   * defaults (see {@code -AuseConservativeDefaultsForUncheckedCode}). Its type parameters then have
   * the widest possible bounds, which are conservative for its clients, but which no overriding
   * method could contain.
   *
   * @return true if the type parameter bounds are correct
   */
  protected boolean checkTypeParameterBounds() {
    if (typeVarMapping == null
        || visitor.atypeFactory.applyConservativeDefaults(overridden.getElement())) {
      return true;
    }
    boolean result = true;
    for (int i = 0; i < overrider.getTypeVariables().size(); i++) {
      // Do not short-circuit, because `checkTypeParameter*Bound` issues warnings.
      result &= checkTypeParameterUpperBound(i);
      result &= checkTypeParameterLowerBound(i);
    }
    return result;
  }

  /**
   * Issues an error if the upper bound of the overriding method's type parameter at the given index
   * is not a supertype of the upper bound of the overridden method's type parameter.
   *
   * @param index the index of the type parameter
   * @return true if the upper bound is correct
   */
  protected boolean checkTypeParameterUpperBound(int index) {
    AnnotatedTypeMirror overriderUpper = overrider.getTypeVariables().get(index).getUpperBound();
    AnnotatedTypeMirror overriddenUpper = overridden.getTypeVariables().get(index).getUpperBound();
    boolean success =
        visitor.typeHierarchy.isSubtype(overriddenUpper, adaptToOverridden(overriderUpper));
    checkTypeParameterBoundMsg(
        success, index, "override.type.parameter.upper", overriderUpper, overriddenUpper);
    return success;
  }

  /**
   * Issues an error if the lower bound of the overriding method's type parameter at the given index
   * is not a subtype of the lower bound of the overridden method's type parameter.
   *
   * @param index the index of the type parameter
   * @return true if the lower bound is correct
   */
  protected boolean checkTypeParameterLowerBound(int index) {
    AnnotatedTypeMirror overriderLower = overrider.getTypeVariables().get(index).getLowerBound();
    AnnotatedTypeMirror overriddenLower = overridden.getTypeVariables().get(index).getLowerBound();
    boolean success =
        visitor.typeHierarchy.isSubtype(adaptToOverridden(overriderLower), overriddenLower);
    checkTypeParameterBoundMsg(
        success, index, "override.type.parameter.lower", overriderLower, overriddenLower);
    return success;
  }

  /**
   * Issues an error if the check of one bound of the overriding method's type parameter at the
   * given index failed. Also prints debugging output if {@code -Ashowchecks} was passed.
   *
   * @param success true if the check succeeded
   * @param index the index of the type parameter
   * @param messageKey the message key, which names the bound that is checked
   * @param overriderBound the bound of the overriding method's type parameter
   * @param overriddenBound the bound of the overridden method's type parameter
   */
  private void checkTypeParameterBoundMsg(
      boolean success,
      int index,
      @CompilerMessageKey String messageKey,
      AnnotatedTypeMirror overriderBound,
      AnnotatedTypeMirror overriddenBound) {
    if (success && !visitor.showchecks) {
      return;
    }

    // The overrider is never a method reference, because typeVarMapping is null for one.
    Tree posTree = ((MethodTree) overriderTree).getTypeParameters().get(index);
    // Print both bounds verbosely.  What is at issue is exactly the bounds' qualifiers, and the
    // non-verbose rendering of a bound can omit the very qualifier that causes the error.  For
    // example, the Nullness Checker prints a `@Nullable` lower bound as "null (NullType)".
    String overriderBoundString = overriderBound.toString(true);
    String overriddenBoundString = overriddenBound.toString(true);

    if (visitor.showchecks) {
      System.out.printf(
          " %s (at %s):%n"
              + "     overrider: %s %s (bound %s)%n"
              + "    overridden: %s %s (bound %s)%n",
          (success
              ? "success: overriding type parameter bound contains overridden"
              : "FAILURE: overriding type parameter bound does not contain overridden"),
          visitor.fileAndLineNumber(posTree),
          overrider,
          overriderType,
          overriderBoundString,
          overridden,
          overriddenType,
          overriddenBoundString);
    }
    if (!success) {
      visitor.checker.reportError(
          posTree,
          messageKey,
          overrider.getElement().getTypeParameters().get(index).getSimpleName(),
          overriderBoundString,
          overriddenBoundString,
          overriderType,
          overrider,
          overriddenType,
          overridden);
    }
  }

  /**
   * Returns true if each parameter type of the overridden method is a subtype of the corresponding
   * parameter type of the overriding method.
   *
   * @return true if the parameter types are correct
   */
  private boolean checkParameters() {
    List<AnnotatedTypeMirror> overriderParams = overrider.getParameterTypes();
    List<AnnotatedTypeMirror> overriddenParams = overridden.getParameterTypes();

    // Fix up method reference parameters.
    // See https://docs.oracle.com/javase/specs/jls/se25/html/jls-15.html#jls-15.13.1
    if (isMethodReference) {
      // The functional interface of an unbound member reference has an extra parameter
      // (the receiver).
      if (MemberReferenceKind.getMemberReferenceKind((MemberReferenceTree) overriderTree)
          == MemberReferenceKind.UNBOUND) {
        overriddenParams = new ArrayList<>(overriddenParams);
        overriddenParams.remove(0);
      }
      // Deal with varargs.  Whether or not the functional interface method is varargs, javac
      // applies the referenced method in variable-arity mode only if it is not applicable in
      // fixed-arity mode (JLS 15.13.1, 15.12.2).  In fixed-arity mode, the varargs parameter
      // corresponds to a single parameter of array type.
      if (TreeUtils.isVarargsCall(overriderTree)) {
        overriderParams =
            AnnotatedTypes.expandVarargsParameters(overriderParams, overriddenParams.size());
      }
    }

    boolean result = true;
    for (int i = 0; i < overriderParams.size(); ++i) {
      AnnotatedTypeMirror capturedParam =
          visitor.atypeFactory.applyCaptureConversion(overriddenParams.get(i));
      // Express the overriding method's parameter type in terms of the overridden method's type
      // variables, so that the two can be compared.  Diagnostics use the unadapted type, which
      // names the type variables that the overriding method declares.
      boolean success =
          visitor.typeHierarchy.isSubtype(capturedParam, adaptToOverridden(overriderParams.get(i)));

      checkParametersMsg(success, i, overriderParams, overriddenParams);
      result &= success;
    }
    return result;
  }

  /**
   * Issues an error about the parameter at {@code index} if it is not valid. If {@code
   * -Ashowchecks} is passed, also prints a message about the check.
   *
   * @param success true if the parameter at {@code index} is valid
   * @param index the index of the parameter that was checked
   * @param overriderParams the parameter types of the overriding method
   * @param overriddenParams the parameter types of the overridden method
   */
  private void checkParametersMsg(
      boolean success,
      int index,
      List<AnnotatedTypeMirror> overriderParams,
      List<AnnotatedTypeMirror> overriddenParams) {
    if (success && !visitor.showchecks) {
      return;
    }

    String msgKey = isMethodReference ? "methodref.param" : "override.param";
    Tree posTree =
        overriderTree instanceof MethodTree overriderMt
            ? overriderMt.getParameters().get(index)
            : overriderTree;

    if (visitor.showchecks) {
      System.out.printf(
          " %s (at %s):%n"
              + "     overrider: %s %s (parameter %d type %s)%n"
              + "    overridden: %s %s"
              + " (parameter %d type %s)%n",
          (success
              ? "success: overridden parameter type is subtype of overriding"
              : "FAILURE: overridden parameter type is not subtype of overriding"),
          visitor.fileAndLineNumber(posTree),
          overrider,
          overriderType,
          index,
          overriderParams.get(index).toString(),
          overridden,
          overriddenType,
          index,
          overriddenParams.get(index).toString());
    }
    if (!success) {
      FoundRequired pair =
          FoundRequired.of(overriderParams.get(index), overriddenParams.get(index));
      // After varargs expansion, several parameter types can come from the varargs parameter,
      // which is the last declared parameter.
      List<? extends VariableElement> declaredParams = overrider.getElement().getParameters();
      visitor.checker.reportError(
          posTree,
          msgKey,
          declaredParams.get(Math.min(index, declaredParams.size() - 1)).toString(),
          pair.found,
          pair.required,
          overriderType,
          overrider,
          overriddenType,
          overridden);
    }
  }

  /**
   * Returns true if the return type of the overridden method is a subtype of the return type of the
   * overriding method.
   *
   * @return true if the return type is correct
   */
  private boolean checkReturn() {
    if ((overriderReturnType.getKind() == TypeKind.VOID)) {
      // Nothing to check.
      return true;
    }
    // Express the overriding method's return type in terms of the overridden method's type
    // variables, so that the two can be compared.
    boolean success =
        visitor.typeHierarchy.isSubtype(
            adaptToOverridden(overriderReturnType), overriddenReturnType);

    // Sometimes the overridden return type of a method reference becomes a captured
    // type variable.  This leads to defaulting that often makes the overriding return type
    // invalid.  We ignore these.  This happens in Issue403/Issue404.
    if (!success
        && isMethodReference
        && TypesUtils.isCapturedTypeVariable(overriddenReturnType.getUnderlyingType())) {
      if (ElementUtils.isMethod(
          overridden.getElement(),
          visitor.functionApply,
          visitor.atypeFactory.getProcessingEnv())) {
        success =
            visitor.typeHierarchy.isSubtype(
                overriderReturnType,
                ((AnnotatedTypeVariable) overriddenReturnType).getUpperBound());
      }
    }

    checkReturnMsg(success);
    return success;
  }

  /**
   * Issues an error message or log message about checking an overriding return type.
   *
   * @param success true if the check succeeded
   */
  private void checkReturnMsg(boolean success) {
    if (success && !visitor.showchecks) {
      return;
    }

    String msgKey = isMethodReference ? "methodref.return" : "override.return";
    Tree posTree =
        overriderTree instanceof MethodTree overriderMt
            ? overriderMt.getReturnType()
            : overriderTree;
    // The return type of a MethodTree is null for a constructor.
    if (posTree == null) {
      posTree = overriderTree;
    }

    if (visitor.showchecks) {
      System.out.printf(
          " %s (at %s):%n"
              + "     overrider: %s %s (return type %s)%n"
              + "    overridden: %s %s (return type %s)%n",
          (success
              ? "success: overriding return type is subtype of overridden"
              : "FAILURE: overriding return type is not subtype of overridden"),
          visitor.fileAndLineNumber(posTree),
          overrider,
          overriderType,
          overrider.getReturnType().toString(),
          overridden,
          overriddenType,
          overridden.getReturnType().toString());
    }
    if (!success) {
      FoundRequired pair = FoundRequired.of(overriderReturnType, overriddenReturnType);
      visitor.checker.reportError(
          posTree,
          msgKey,
          pair.found,
          pair.required,
          overriderType,
          overrider,
          overriddenType,
          overridden);
    }
  }

  /**
   * Checks that {@code mustSubset} is a subset of {@code set} in the following sense: For every
   * expression in {@code mustSubset} there must be the same expression in {@code set}, with the
   * same (or a stronger) annotation.
   *
   * <p>This uses field {@link BaseTypeVisitor#methodTree} to determine where to issue an error
   * message.
   *
   * @param overriderType the subtype
   * @param overriddenType the supertype
   * @param mustSubset annotations that should be weaker
   * @param set annotations that should be stronger
   * @param messageKey message key for error messages
   */
  private void checkContractsSubset(
      AnnotatedTypeMirror overriderType,
      AnnotatedDeclaredType overriddenType,
      Set<LocalizedContract> mustSubset,
      Set<LocalizedContract> set,
      @CompilerMessageKey String messageKey) {

    // In a final class, `super.m()` and `this.m()` are the same call if the class does not
    // override `m`.  The contracts are compared by `JavaExpression.equals`, which does not know
    // that the class is final.  But a `ThisReference` does not record whether it is the method's
    // own receiver or an enclosing instance such as `Outer.this`, so the rewriting would make
    // `super.m()` equal to `Outer.this.m()`.  So, if a contract names an enclosing instance, do not
    // rewrite.
    TypeElement overriderClass = ElementUtils.enclosingTypeElement(overrider.getElement());
    if (overriderClass != null
        && ElementUtils.isFinal(overriderClass)
        && !namesEnclosingInstance(mustSubset, overriderClass)
        && !namesEnclosingInstance(set, overriderClass)) {
      mustSubset = superCallsToThisInFinalClass(mustSubset, overriderClass);
      set = superCallsToThisInFinalClass(set, overriderClass);
    }

    for (LocalizedContract weak : mustSubset) {
      JavaExpression jexpr = weak.expression();
      TypeMirror jexprTM = jexpr.getType();

      // Is there a contract of the same receiver, whose annotation is a subtype?
      boolean found =
          set.stream()
              .anyMatch(strong ->
                  jexpr.equals(strong.expression())
                      && visitor.qualHierarchy.isSubtypeShallow(
                          strong.annotation(), jexprTM, weak.annotation(), jexprTM));

      if (!found) {

        String overriddenTypeString = overriddenType.getUnderlyingType().asElement().toString();
        String overriderTypeString;
        if (overriderType.getKind() == TypeKind.DECLARED) {
          DeclaredType overriderTypeMirror =
              ((AnnotatedDeclaredType) overriderType).getUnderlyingType();
          overriderTypeString = overriderTypeMirror.asElement().toString();
        } else {
          overriderTypeString = overriderType.toString();
        }

        // weak.annotation() is the AnnotationMirror that is too strong.  It might be from the
        // precondition or the postcondition.

        // These are the annotations that are too weak.
        StringJoiner strongRelevantAnnos = new StringJoiner(" ").setEmptyValue("no information");
        for (LocalizedContract strong : set) {
          if (jexpr.equals(strong.expression())) {
            strongRelevantAnnos.add(strong.annotation().toString());
          }
        }

        Object overriddenAnno;
        Object overriderAnno;
        if (messageKey.contains(".precondition.")) {
          overriddenAnno = strongRelevantAnnos;
          overriderAnno = weak.annotation();
        } else {
          overriddenAnno = weak.annotation();
          overriderAnno = strongRelevantAnnos;
        }

        MethodTree methodTree = visitor.methodTree;
        assert methodTree != null
            : "@AssumeAssertion(nullness): contracts are checked only for a method declaration";
        visitor.checker.reportError(
            methodTree,
            messageKey,
            jexpr,
            methodTree.getName(),
            overriddenTypeString,
            overriddenAnno,
            overriderTypeString,
            overriderAnno);
      }
    }
  }

  /**
   * Returns the given contracts, with each expression rewritten by {@link
   * DisallowedSideEffects#superCallsToThisInFinalClass}.
   *
   * @param contracts localized contracts
   * @param thisClass the class of {@code this}
   * @return the contracts, with each call {@code super.m()} that invokes the same method as {@code
   *     this.m()} rewritten to {@code this.m()}
   */
  private Set<LocalizedContract> superCallsToThisInFinalClass(
      Set<LocalizedContract> contracts, TypeElement thisClass) {
    if (contracts.isEmpty()) {
      return contracts;
    }
    Set<LocalizedContract> result = ArraySet.newArraySetOrHashSet(contracts.size());
    for (LocalizedContract contract : contracts) {
      result.add(
          new LocalizedContract(
              DisallowedSideEffects.superCallsToThisInFinalClass(
                  contract.expression(), thisClass, visitor.atypeFactory),
              contract.annotation()));
    }
    return result;
  }

  /**
   * Returns true if the expression of one of the given contracts contains a {@link ThisReference}
   * that might denote an enclosing instance, such as {@code Outer.this}, rather than the receiver
   * of the method whose body the contracts are localized to.
   *
   * @param contracts localized contracts
   * @param thisClass the class of {@code this} in the method whose body the contracts are localized
   *     to
   * @return true if one of the contracts might name an enclosing instance
   */
  private static boolean namesEnclosingInstance(
      Set<LocalizedContract> contracts, TypeElement thisClass) {
    TypeMirror thisType = thisClass.asType();
    boolean[] found = {false};
    JavaExpressionScanner<Void> scanner =
        new JavaExpressionScanner<Void>() {
          @Override
          protected Void visitThisReference(ThisReference thisExpr, Void unused) {
            if (DisallowedSideEffects.isPossiblyEnclosingInstance(thisExpr.getType(), thisType)) {
              found[0] = true;
            }
            return null;
          }
        };
    for (LocalizedContract contract : contracts) {
      scanner.scan(contract.expression(), null);
      if (found[0]) {
        return true;
      }
    }
    return false;
  }

  /**
   * Localizes some contracts -- that is, viewpoint-adapts them to some method body, according to
   * the value of {@link BaseTypeVisitor#methodTree}.
   *
   * <p>The input is a set of {@link Contract}s, each of which contains an expression string and an
   * annotation. In a {@link Contract}, Java expressions are exactly as written in source code, not
   * standardized or viewpoint-adapted.
   *
   * <p>The output is a set of {@link LocalizedContract}s, each of which pairs a {@link
   * JavaExpression} (parsed expression string) with a standardized annotation (with respect to the
   * path of {@link BaseTypeVisitor#methodTree}). This method discards any contract whose expression
   * cannot be parsed into a JavaExpression.
   *
   * @param contractSet a set of contracts
   * @param methodType the type of the method that the contracts are for
   * @return localized contracts
   */
  private Set<LocalizedContract> parseAndLocalizeContracts(
      Set<? extends Contract> contractSet, AnnotatedExecutableType methodType) {
    if (contractSet.isEmpty()) {
      return Collections.emptySet();
    }

    // This is the path to a place where the contract is being used, which might or might not be
    // where the contract was defined.  For example, methodTree might be an overriding
    // definition, and the contract might be for a superclass.
    MethodTree methodTree = visitor.methodTree;
    assert methodTree != null
        : "@AssumeAssertion(nullness): contracts are checked only for a method declaration";

    StringToJavaExpression stringToJavaExpr =
        expression -> {
          JavaExpression javaExpr =
              StringToJavaExpression.atMethodDecl(
                  expression, methodType.getElement(), visitor.checker);
          // methodType.getElement() is not necessarily the same method as methodTree, so
          // viewpoint-adapt it to methodTree.
          return javaExpr.atMethodBody(methodTree);
        };

    Set<LocalizedContract> result = ArraySet.newArraySetOrHashSet(contractSet.size());
    for (Contract p : contractSet) {
      String expressionString = p.expressionString;
      AnnotationMirror annotation =
          p.viewpointAdaptDependentTypeAnnotation(
              visitor.atypeFactory, stringToJavaExpr, methodTree);
      JavaExpression exprJe;
      try {
        // TODO: currently, these expressions are parsed many times.
        // This could be optimized to store the result the first time.
        // (same for other annotations)
        exprJe = stringToJavaExpr.toJavaExpression(expressionString);
      } catch (JavaExpressionParseException e) {
        // report errors here
        visitor.checker.report(methodTree, new DiagMessage(e));
        continue;
      }
      @SuppressWarnings("nullness:argument") // the lambda stringToJavaExpr never returns null
      LocalizedContract contract = new LocalizedContract(exprJe, annotation);
      result.add(contract);
    }
    return result;
  }

  /**
   * Filters the set of conditional postconditions to return only those whose annotation result
   * value matches the value of the given boolean {@code b}. For example, if {@code b == true}, then
   * the following {@code @EnsuresNonNullIf} conditional postcondition would match:<br>
   * {@code @EnsuresNonNullIf(expression="#1", result=true)}<br>
   * {@code boolean equals(@Nullable Object o)}
   *
   * @param conditionalPostconditions each is a ConditionalPostcondition
   * @param b the value required for the {@code result} element
   * @return all the given conditional postconditions whose {@code result} is {@code b}
   */
  private Set<Postcondition> filterConditionalPostconditions(
      Set<ConditionalPostcondition> conditionalPostconditions, boolean b) {
    if (conditionalPostconditions.isEmpty()) {
      return Collections.emptySet();
    }

    Set<Postcondition> result =
        ArraySet.newArraySetOrLinkedHashSet(conditionalPostconditions.size());
    for (Contract c : conditionalPostconditions) {
      ConditionalPostcondition p = (ConditionalPostcondition) c;
      if (p.resultValue == b) {
        result.add(new Postcondition(p.expressionString, p.annotation, p.contractAnnotation));
      }
    }
    return result;
  }

  /**
   * A contract that has been viewpoint-adapted to a particular method body.
   *
   * @param expression the contract's Java expression
   * @param annotation the contract's annotation, standardized with respect to the method body
   */
  private record LocalizedContract(JavaExpression expression, AnnotationMirror annotation) {}
}
