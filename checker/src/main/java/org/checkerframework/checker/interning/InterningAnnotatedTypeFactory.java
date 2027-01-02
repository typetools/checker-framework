package org.checkerframework.checker.interning;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.tools.javac.code.Symbol.MethodSymbol;
import com.sun.tools.javac.code.Type;
import java.util.List;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.interning.qual.InternMethod;
import org.checkerframework.checker.interning.qual.Interned;
import org.checkerframework.checker.interning.qual.InternedDistinct;
import org.checkerframework.checker.interning.qual.PolyInterned;
import org.checkerframework.checker.interning.qual.UnknownInterned;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.basetype.BaseAnnotatedTypeFactory;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.qual.DefaultQualifier;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedPrimitiveType;
import org.checkerframework.framework.type.treeannotator.ListTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.TreeAnnotator;
import org.checkerframework.framework.type.typeannotator.DefaultQualifierForUseTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.ListTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.TypeAnnotator;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * An {@link AnnotatedTypeFactory} that accounts for the properties of the Interned type system.
 * This type factory will add the {@link Interned} annotation to a type if the input:
 *
 * <ol>
 *   <li value="1">is a String literal
 *   <li value="2">is a class literal
 *   <li value="3">has an enum type
 *   <li value="4">has a primitive type
 *   <li value="5">has the type java.lang.Class
 *   <li value="6">is a use of a class declared to be @Interned
 * </ol>
 *
 * This type factory adds {@link InternedDistinct} to formal parameters that have a {@code @}{@link
 * FindDistinct} declaration annotation. (TODO: That isn't a good implementation, because it is not
 * accurate: the value might be equals() to some other Java value. More seriously, it permits too
 * much. Writing {@code @FindDistinct} should permit equality tests on the given formal parameter,
 * but should not (for example) permit the formal parameter to be assigned into an
 * {@code @InternedDistinct} location.)
 *
 * <p>This factory extends {@link BaseAnnotatedTypeFactory} and inherits its functionality,
 * including: flow-sensitive qualifier inference, qualifier polymorphism (of {@link PolyInterned}),
 * implicit annotations via {@link org.checkerframework.framework.qual.DefaultFor} on {@link
 * Interned} (to handle cases 1, 2, 4), and user-specified defaults via {@link DefaultQualifier}.
 * Case 5 is handled by the stub library.
 */
public class InterningAnnotatedTypeFactory extends BaseAnnotatedTypeFactory {

  /** The {@link UnknownInterned} annotation. */
  final AnnotationMirror TOP = AnnotationBuilder.fromClass(elements, UnknownInterned.class);

  /** The {@link Interned} annotation. */
  final AnnotationMirror INTERNED = AnnotationBuilder.fromClass(elements, Interned.class);

  /** The {@link InternedDistinct} annotation. */
  final AnnotationMirror INTERNED_DISTINCT =
      AnnotationBuilder.fromClass(elements, InternedDistinct.class);

  /** A set containing just {@link #INTERNED}. */
  final AnnotationMirrorSet INTERNED_SET = AnnotationMirrorSet.singleton(INTERNED);

  /**
   * Creates a new {@link InterningAnnotatedTypeFactory}.
   *
   * @param checker the checker to use
   */
  @SuppressWarnings("this-escape")
  public InterningAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker);

    // If you update the following, also update ../../../../../docs/manual/interning-checker.tex
    addAliasedTypeAnnotation("com.sun.istack.internal.Interned", INTERNED);

    this.postInit();
  }

  @Override
  protected DefaultQualifierForUseTypeAnnotator createDefaultForUseTypeAnnotator() {
    return new InterningDefaultQualifierForUseTypeAnnotator(this);
  }

  /**
   * Does not add defaults for type uses on constructor results. Constructor results should be
   * {@code @UnknownInterned} by default.
   */
  static class InterningDefaultQualifierForUseTypeAnnotator
      extends DefaultQualifierForUseTypeAnnotator {

    public InterningDefaultQualifierForUseTypeAnnotator(AnnotatedTypeFactory typeFactory) {
      super(typeFactory);
    }

    @Override
    public Void visitExecutable(AnnotatedExecutableType type, Void p) {
      MethodSymbol methodElt = (MethodSymbol) type.getElement();

      if (methodElt == null || methodElt.getKind() != ElementKind.CONSTRUCTOR) {
        // Annotate method returns, not constructors.
        scan(type.getReturnType(), p);
      }
      AnnotatedTypeMirror receiverType = type.getReceiverType();
      if (receiverType != null
          // Intern method may be called on UnknownInterned object, so its receiver should
          // not be annotated as @Interned.
          && atypeFactory.getDeclAnnotation(methodElt, InternMethod.class) == null) {
        scanAndReduce(receiverType, p, null);
      }
      scanAndReduce(type.getParameterTypes(), p, null);
      scanAndReduce(type.getThrownTypes(), p, null);
      scanAndReduce(type.getTypeVariables(), p, null);
      return null;
    }
  }

  @Override
  public AnnotationMirrorSet getTypeDeclarationBounds(TypeMirror typeMirror) {
    if (typeMirror.getKind() == TypeKind.DECLARED
        && ((DeclaredType) typeMirror).asElement().getKind() == ElementKind.ENUM) {
      return INTERNED_SET;
    }
    return super.getTypeDeclarationBounds(typeMirror);
  }

  @Override
  protected TreeAnnotator createTreeAnnotator() {
    return new ListTreeAnnotator(super.createTreeAnnotator(), new InterningTreeAnnotator(this));
  }

  @Override
  protected TypeAnnotator createTypeAnnotator() {
    return new ListTypeAnnotator(new InterningTypeAnnotator(this), super.createTypeAnnotator());
  }

  @Override
  public void addComputedTypeAnnotations(Tree tree, AnnotatedTypeMirror type, boolean useFlow) {
    Element element = TreeUtils.elementFromTree(tree);
    if (!type.hasPrimaryAnnotationInHierarchy(INTERNED)
        && ElementUtils.isCompileTimeConstant(element)) {
      type.addAnnotation(INTERNED);
    }
    super.addComputedTypeAnnotations(tree, type, useFlow);
  }

  @Override
  public void addComputedTypeAnnotationsForWarnRedundant(
      Tree tree, AnnotatedTypeMirror type, boolean useFlow) {
    // Compared to `addComputedTypeAnnotations()`,
    // does not check whether the element is a compile-time constant.
    super.addComputedTypeAnnotations(tree, type, useFlow);
  }

  @Override
  public void addComputedTypeAnnotations(Element element, AnnotatedTypeMirror type) {
    if (!type.hasPrimaryAnnotationInHierarchy(INTERNED)
        && ElementUtils.isCompileTimeConstant(element)) {
      type.addAnnotation(INTERNED);
    }
    super.addComputedTypeAnnotations(element, type);
  }

  /** A class for adding annotations based on a tree. */
  private class InterningTreeAnnotator extends TreeAnnotator {

    InterningTreeAnnotator(InterningAnnotatedTypeFactory atypeFactory) {
      super(atypeFactory);
    }

    @Override
    public Void visitBinary(BinaryTree tree, AnnotatedTypeMirror type) {
      if (TreeUtils.isCompileTimeString(tree)) {
        type.replaceAnnotation(INTERNED);
      } else if (TreeUtils.isStringConcatenation(tree)) {
        type.replaceAnnotation(TOP);
      } else if (type.getKind().isPrimitive()
          || tree.getKind() == Tree.Kind.EQUAL_TO
          || tree.getKind() == Tree.Kind.NOT_EQUAL_TO) {
        type.replaceAnnotation(INTERNED);
      } else {
        type.replaceAnnotation(TOP);
      }
      return super.visitBinary(tree, type);
    }

    /* Compound assignments never result in an interned result.
     */
    @Override
    public Void visitCompoundAssignment(CompoundAssignmentTree tree, AnnotatedTypeMirror type) {
      type.replaceAnnotation(TOP);
      return super.visitCompoundAssignment(tree, type);
    }

    @Override
    public Void visitTypeCast(TypeCastTree tree, AnnotatedTypeMirror type) {
      if (TreeUtils.typeOf(tree.getType()).getKind().isPrimitive()) {
        type.replaceAnnotation(INTERNED);
      } else if (!hasExplicitInterningQualifier(tree.getType())) {
        // A cast such as `(Integer) 5` boxes a constant to a cached, interned object.
        TypeKind exprKind = TreeUtils.typeOf(tree.getExpression()).getKind();
        if (exprKind.isPrimitive() && isCachedWhenBoxed(tree.getExpression(), exprKind)) {
          type.replaceAnnotation(INTERNED);
        }
      }
      return super.visitTypeCast(tree, type);
    }

    @Override
    public Void visitNewArray(NewArrayTree tree, AnnotatedTypeMirror type) {
      // The PropagationTreeAnnotator gives the component type of `new Integer[] {5}`
      // @UnknownInterned, because it does not know that the boxed initializer is a cached
      // constant.  Use @Interned if every initializer is interned after any boxing.
      List<? extends ExpressionTree> inits = tree.getInitializers();
      AnnotatedTypeMirror componentType = ((AnnotatedArrayType) type).getComponentType();
      TypeMirror componentTM = componentType.getUnderlyingType();
      if (inits != null
          && !inits.isEmpty()
          && !componentTM.getKind().isPrimitive()
          && !hasExplicitInterningQualifier(tree.getType())
          && componentType.hasPrimaryAnnotation(TOP)
          && inits.stream().allMatch(init -> isInternedArrayInitializer(init, componentTM))) {
        componentType.replaceAnnotation(INTERNED);
      }
      return super.visitNewArray(tree, type);
    }

    /**
     * Returns true if {@code typeTree} has an explicitly-written qualifier of the interning type
     * system, as in {@code @UnknownInterned Integer}. Returns false for a type tree that has only
     * annotations of other type systems.
     *
     * @param typeTree a type tree, or null
     * @return true if {@code typeTree} has an explicitly-written interning qualifier
     */
    private boolean hasExplicitInterningQualifier(@Nullable Tree typeTree) {
      if (!(typeTree instanceof AnnotatedTypeTree annotatedTypeTree)) {
        return false;
      }
      for (AnnotationMirror anno :
          TreeUtils.annotationsFromTypeAnnotationTrees(annotatedTypeTree.getAnnotations())) {
        if (isSupportedQualifier(canonicalAnnotation(anno))) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns true if {@code init}, an initializer of an array whose component type is the
     * reference type {@code componentTM}, is interned after any boxing conversion.
     *
     * @param init an array initializer
     * @param componentTM the component type of the array, which is a reference type
     * @return true if {@code init} is interned after any boxing conversion
     */
    private boolean isInternedArrayInitializer(ExpressionTree init, TypeMirror componentTM) {
      TypeKind initKind = TreeUtils.typeOf(init).getKind();
      if (initKind.isPrimitive()) {
        // A constant initializer might be narrowed before it is boxed, as in `new Byte[] {1}`.
        TypeKind boxedKind =
            TypesUtils.isBoxedPrimitive(componentTM)
                ? types.unboxedType(componentTM).getKind()
                : initKind;
        return isCachedWhenBoxed(init, boxedKind);
      }
      AnnotationMirror anno =
          atypeFactory.getAnnotatedType(init).getAnnotationInHierarchy(INTERNED);
      return anno != null && qualHierarchy.isSubtypeShallow(anno, INTERNED, componentTM);
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree tree, AnnotatedTypeMirror type) {
      // A call such as `Integer.valueOf(5)` returns a cached, interned object.  Because javac
      // implements a boxing conversion by such a call, this also handles the boxing conversions
      // that the CFG makes explicit.
      ExecutableElement method = TreeUtils.elementFromUse(tree);
      if (isPrimitiveValueOf(method)
          && isCachedWhenBoxed(
              tree.getArguments().get(0), types.unboxedType(method.getReturnType()).getKind())) {
        type.replaceAnnotation(INTERNED);
      }
      return super.visitMethodInvocation(tree, type);
    }

    @Override
    public Void visitIdentifier(IdentifierTree tree, AnnotatedTypeMirror type) {
      Element e = TreeUtils.elementFromUse(tree);
      if (atypeFactory.getDeclAnnotation(e, FindDistinct.class) != null) {
        // TODO: See note above about this being a poor implementation.
        type.replaceAnnotation(INTERNED_DISTINCT);
      }
      return super.visitIdentifier(tree, type);
    }
  }

  /** Adds @Interned to enum types. */
  private class InterningTypeAnnotator extends TypeAnnotator {

    InterningTypeAnnotator(InterningAnnotatedTypeFactory atypeFactory) {
      super(atypeFactory);
    }

    @Override
    public Void visitDeclared(AnnotatedDeclaredType t, Void p) {
      // case 3: Enum types, and the Enum class itself, are interned
      Element elt = t.getUnderlyingType().asElement();
      assert elt != null;
      if (elt.getKind() == ElementKind.ENUM) {
        t.replaceAnnotation(INTERNED);
      }
      return super.visitDeclared(t, p);
    }

    @Override
    public Void visitPrimitive(AnnotatedPrimitiveType t, Void p) {
      // case 4: primitive types are interned
      t.replaceAnnotation(INTERNED);
      return super.visitPrimitive(t, p);
    }
  }

  /**
   * Returns a copy of {@code annos} in which @Interned replaces the interning type annotation, if
   * any, because all primitives can safely use ==. See case 4 in the class comments.
   *
   * <p>{@inheritDoc}
   */
  @Override
  public AnnotationMirrorSet getUnboxedAnnotations(
      AnnotationMirrorSet annos, TypeKind primitiveKind) {
    return replaceInterningAnnotation(annos, INTERNED);
  }

  /**
   * Returns a copy of {@code annos} in which @UnknownInterned replaces the interning type
   * annotation, if any, because a boxed value need not be interned, even though every primitive is.
   * For example, {@code Integer.valueOf(1000) == Integer.valueOf(1000)} can be false. The
   * exceptions are {@code boolean} and {@code byte}: {@code Boolean.valueOf()} and {@code
   * Byte.valueOf()} return a cached object for every value, so a boxed {@code boolean} or {@code
   * byte} is @Interned.
   *
   * <p>{@inheritDoc}
   */
  @Override
  public AnnotationMirrorSet getBoxedAnnotations(
      AnnotationMirrorSet annos, TypeKind primitiveKind) {
    boolean everyValueCached = primitiveKind == TypeKind.BOOLEAN || primitiveKind == TypeKind.BYTE;
    return replaceInterningAnnotation(annos, everyValueCached ? INTERNED : TOP);
  }

  /**
   * Returns an @Interned type if boxing the value of {@code tree} yields a cached object, as for
   * the constant {@code 5}.
   *
   * <p>{@inheritDoc}
   */
  @Override
  public AnnotatedDeclaredType getBoxedType(ExpressionTree tree, AnnotatedPrimitiveType type) {
    AnnotatedDeclaredType result = super.getBoxedType(tree, type);
    if (isCachedWhenBoxed(tree, type.getKind())) {
      result.replaceAnnotation(INTERNED);
    }
    return result;
  }

  /**
   * Returns true if {@code method} is the {@code valueOf} method of a boxed primitive whose formal
   * parameter is a primitive, such as {@code Integer.valueOf(int)}. Returns false for {@code
   * Integer.valueOf(String)}, and for a method declared outside the boxed primitive class.
   *
   * @param method a method
   * @return true if {@code method} is the {@code valueOf} method of a boxed primitive whose formal
   *     parameter is a primitive
   */
  private static boolean isPrimitiveValueOf(ExecutableElement method) {
    return method.getSimpleName().contentEquals("valueOf")
        && method.getModifiers().contains(Modifier.STATIC)
        && method.getParameters().size() == 1
        && method.getParameters().get(0).asType().getKind().isPrimitive()
        && TypesUtils.isBoxedPrimitive(method.getReturnType())
        // Exclude a user-defined method such as `static Integer valueOf(int x)`.
        && TypesUtils.isDeclaredOfName(
            method.getReturnType(),
            ((TypeElement) method.getEnclosingElement()).getQualifiedName());
  }

  /**
   * Returns true if boxing the value of {@code tree} to the boxed primitive of {@code boxedKind}
   * yields a cached object (JLS 5.1.7). That is the case if {@code boxedKind} is {@code boolean} or
   * {@code byte}, whatever the value of {@code tree}. Otherwise, {@code tree} must be a constant
   * expression (JLS 15.29): a {@code char} from {@code '\u0000'} to {@code '\u007f'}, or a {@code
   * short}, {@code int}, or {@code long} from -128 to 127. For example, returns true for {@code 5}
   * and {@code int}, because every boxing of {@code 5} to {@code Integer} yields the same object,
   * and returns false for {@code 1000} and {@code int}.
   *
   * @param tree an expression of primitive type
   * @param boxedKind the primitive type whose boxed primitive {@code tree} is converted to, such as
   *     {@code int} for {@code Integer}; it differs from the type of {@code tree} when a constant
   *     is narrowed before it is boxed, as in {@code Byte b = 1;}
   * @return true if boxing the value of {@code tree} to the boxed primitive of {@code boxedKind}
   *     yields a cached object
   */
  public boolean isCachedWhenBoxed(ExpressionTree tree, TypeKind boxedKind) {
    if (boxedKind == TypeKind.BOOLEAN || boxedKind == TypeKind.BYTE) {
      // `Boolean.valueOf` and `Byte.valueOf` return a cached object for every value.
      return true;
    }
    Type type = (Type) TreeUtils.typeOf(tree);
    // javac represents a constant of type boolean, byte, char, short, or int as an Integer.
    if (type == null || !(type.constValue() instanceof Number value)) {
      return false;
    }
    long longValue = value.longValue();
    return switch (boxedKind) {
      case CHAR -> 0 <= longValue && longValue <= 0x7f;
      case SHORT, INT, LONG -> -128 <= longValue && longValue <= 127;
      default -> false;
    };
  }

  /**
   * Returns a copy of {@code annos} in which {@code interningAnno} replaces the annotation of the
   * interning hierarchy, if any.
   *
   * @param annos a set of annotations
   * @param interningAnno an annotation of the interning hierarchy
   * @return a copy of {@code annos} that contains {@code interningAnno} in place of the annotation
   *     of the interning hierarchy
   */
  private AnnotationMirrorSet replaceInterningAnnotation(
      AnnotationMirrorSet annos, AnnotationMirror interningAnno) {
    AnnotationMirrorSet result = new AnnotationMirrorSet(annos);
    AnnotationMirror old = qualHierarchy.findAnnotationInSameHierarchy(annos, interningAnno);
    if (old != null) {
      result.remove(old);
    }
    result.add(interningAnno);
    return result;
  }
}
