package org.checkerframework.common.basetype;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.IntersectionTypeTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.WildcardTree;
import com.sun.tools.javac.tree.JCTree.JCVariableDecl;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.compilermsgs.qual.CompilerMessageKey;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.source.DiagMessage;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedPrimitiveType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.AnnotatedTypeParameterBounds;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.TypeHierarchy;
import org.checkerframework.framework.type.visitor.AnnotatedTypeScanner;
import org.checkerframework.framework.type.visitor.SimpleAnnotatedTypeScanner;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeAnnotationUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.ArrayMap;

/**
 * A visitor to validate the types in a tree.
 *
 * <p>The validator is called on the type of every expression, such as on the right-hand side of
 * {@code x = Optional.of(Optional.of("baz"));}. However, note that the type of the right-hand side
 * is {@code Optional<? extends Object>}, not {@code Optional<Optional<String>>}.
 *
 * <p>Note: A TypeValidator (this class and its subclasses) cannot tell whether an annotation was
 * written by a programmer or defaulted/inferred/computed by the Checker Framework, because the
 * AnnotatedTypeMirror does not make distinctions about which annotations in an AnnotatedTypeMirror
 * were explicitly written and which were added by a checker. To issue a warning/error only when a
 * programmer writes an annotation, override {@link BaseTypeVisitor#visitAnnotatedType} and {@link
 * BaseTypeVisitor#visitVariable}.
 */
public class BaseTypeValidator extends AnnotatedTypeScanner<Void, Tree> implements TypeValidator {
  /**
   * True if the type is valid. This is side-effected by the visitor, and read at the end of
   * visiting.
   */
  protected boolean isValid = true;

  /** True if the primary annotation on the top-level type should be checked. */
  protected boolean checkTopLevelDeclaredOrPrimitiveType = true;

  /** BaseTypeChecker. */
  protected final BaseTypeChecker checker;

  /** BaseTypeVisitor. */
  protected final BaseTypeVisitor<?> visitor;

  /** AnnotatedTypeFactory. */
  protected final AnnotatedTypeFactory atypeFactory;

  /** The qualifier hierarchy. */
  protected final QualifierHierarchy qualHierarchy;

  // TODO: clean up coupling between components
  public BaseTypeValidator(
      BaseTypeChecker checker, BaseTypeVisitor<?> visitor, AnnotatedTypeFactory atypeFactory) {
    this.checker = checker;
    this.visitor = visitor;
    this.atypeFactory = atypeFactory;
    this.qualHierarchy = atypeFactory.getQualifierHierarchy();
  }

  /**
   * Validates the type against the given tree. This method both issues error messages and also
   * returns a boolean value.
   *
   * <p>This is the entry point to the type validator. Neither this method nor visit should be
   * called directly by a visitor; instead, use {@link BaseTypeVisitor#validateTypeOf(Tree)}.
   *
   * <p>This method is only called on top-level types, but it validates the entire type including
   * components of a compound type. Subclasses should override this only if there is special-case
   * behavior that should be performed only on top-level types.
   *
   * @param type the type to validate
   * @param tree the tree from which the type originated. If the tree is a method tree, {@code type}
   *     is its return type. If the tree is a variable tree, {@code type} is the variable's type.
   * @return true if the type is valid
   */
  @Override
  public boolean isValid(AnnotatedTypeMirror type, Tree tree) {
    List<DiagMessage> diagMessages = isValidStructurally(qualHierarchy, type);
    if (!diagMessages.isEmpty()) {
      for (DiagMessage d : diagMessages) {
        checker.report(tree, d);
      }
      return false;
    }
    this.isValid = true;
    this.checkTopLevelDeclaredOrPrimitiveType =
        shouldCheckTopLevelDeclaredOrPrimitiveType(type, tree);
    visit(type, tree);
    return this.isValid;
  }

  /**
   * Returns true if the top-level declared or primitive type should be checked.
   *
   * <p>If {@code type} is not a declared or primitive type, then this method returns true.
   *
   * <p>The top-level type is not checked if the tree is a local variable or an expression tree.
   *
   * @param type the AnnotatedTypeMirror being validated
   * @param tree a Tree whose type is {@code type}
   * @return true if the top-level type should be checked, if {@code type} is a declared or
   *     primitive type
   */
  protected boolean shouldCheckTopLevelDeclaredOrPrimitiveType(
      AnnotatedTypeMirror type, Tree tree) {
    if (type.getKind() != TypeKind.DECLARED && !type.getKind().isPrimitive()) {
      return true;
    }
    return !TreeUtils.isLocalVariable(tree)
        && (!TreeUtils.isExpressionTree(tree) || TreeUtils.isTypeTree(tree));
  }

  /**
   * Performs some well-formedness checks on the given {@link AnnotatedTypeMirror}. Returns a list
   * of failures. If successful, returns an empty list. The method will never return failures for a
   * valid type, but might not catch all invalid types.
   *
   * <p>This method ensures that the type is structurally or lexically well-formed, but it does not
   * check whether the annotations are semantically sensible. Subclasses should generally override
   * visit methods such as {@link #visitDeclared} rather than this method.
   *
   * <p>Currently, this implementation checks the following (subclasses can extend this behavior):
   *
   * <ol>
   *   <li>There should not be multiple annotations from the same qualifier hierarchy.
   *   <li>There should not be more annotations than the width of the QualifierHierarchy.
   *   <li>If the type is not a type variable, then the number of annotations should be the same as
   *       the width of the QualifierHierarchy.
   *   <li>These properties should also hold recursively for component types of arrays and for
   *       bounds of type variables and wildcards.
   * </ol>
   *
   * This does not test whether the Java type is relevant, because by the time this method is
   * called, the type includes some non-programmer-written annotations.
   *
   * @param qualHierarchy the QualifierHierarchy
   * @param type the type to test
   * @return list of reasons the type is invalid, or empty list if the type is valid
   */
  protected List<DiagMessage> isValidStructurally(
      QualifierHierarchy qualHierarchy, AnnotatedTypeMirror type) {
    SimpleAnnotatedTypeScanner<List<DiagMessage>, QualifierHierarchy> scanner =
        new SimpleAnnotatedTypeScanner<List<DiagMessage>, QualifierHierarchy>(
            (atm, q) -> isTopLevelValidType(q, atm),
            DiagMessage::mergeLists,
            Collections.emptyList());
    return scanner.visit(type, qualHierarchy);
  }

  /**
   * Checks every property listed in {@link #isValidStructurally}, but only for the top level type.
   * If successful, returns an empty list. If not successful, returns diagnostics.
   *
   * @param qualHierarchy the QualifierHierarchy
   * @param type the type to be checked
   * @return the diagnostics indicating failure, or an empty list if successful
   */
  // This method returns a singleton or empyty list.  Its return type is List rather than
  // DiagMessage (with null indicting success) because its caller, isValidStructurally(), expects
  // a list.
  protected List<DiagMessage> isTopLevelValidType(
      QualifierHierarchy qualHierarchy, AnnotatedTypeMirror type) {
    // multiple annotations from the same hierarchy
    AnnotationMirrorSet annotations = type.getPrimaryAnnotations();
    AnnotationMirrorSet seenTops = new AnnotationMirrorSet();
    for (AnnotationMirror anno : annotations) {
      AnnotationMirror top = qualHierarchy.getTopAnnotation(anno);
      if (AnnotationUtils.containsSame(seenTops, top)) {
        return Collections.singletonList(DiagMessage.error("conflicting.annos", annotations, type));
      }
      seenTops.add(top);
    }

    boolean canHaveEmptyAnnotationSet = QualifierHierarchy.canHaveEmptyAnnotationSet(type);

    // wrong number of annotations
    if (!canHaveEmptyAnnotationSet && seenTops.size() < qualHierarchy.getWidth()) {
      return Collections.singletonList(DiagMessage.error("too.few.annotations", annotations, type));
    }

    // success
    return Collections.emptyList();
  }

  protected void reportValidityResult(
      @CompilerMessageKey String errorType, AnnotatedTypeMirror type, Tree p) {
    checker.reportError(p, errorType, type.getPrimaryAnnotations(), type.toString());
    isValid = false;
  }

  /**
   * Like {@link #reportValidityResult}, but the type is printed in the error message without
   * annotations. This method would print "annotation @NonNull is not permitted on type int",
   * whereas {@link #reportValidityResult} would print "annotation @NonNull is not permitted on
   * type @NonNull int". In addition, when the underlying type is a compound type such as
   * {@code @Bad List<String>}, the erased type will be used, i.e., "{@code List}" will print
   * instead of "{@code @Bad List<String>}".
   */
  protected void reportValidityResultOnUnannotatedType(
      @CompilerMessageKey String errorType, AnnotatedTypeMirror type, Tree p) {
    TypeMirror underlying =
        TypeAnnotationUtils.unannotatedType(type.getErased().getUnderlyingType());
    checker.reportError(p, errorType, type.getPrimaryAnnotations(), underlying.toString());
    isValid = false;
  }

  /**
   * Most errors reported by this class are of the form type.invalid. This method reports when the
   * bounds of a wildcard or type variable don't make sense. Bounds make sense when the effective
   * annotations on the upper bound are supertypes of those on the lower bounds for all hierarchies.
   * To ensure that this subtlety is not lost on users, we report "bound" and print the bounds along
   * with the invalid type rather than a "type.invalid".
   *
   * @param type the type with invalid bounds
   * @param tree where to report the error
   */
  protected void reportInvalidBounds(AnnotatedTypeMirror type, Tree tree) {
    final String label;
    final AnnotatedTypeMirror upperBound;
    final AnnotatedTypeMirror lowerBound;

    switch (type.getKind()) {
      case TYPEVAR -> {
        label = "type parameter";
        upperBound = ((AnnotatedTypeVariable) type).getUpperBound();
        lowerBound = ((AnnotatedTypeVariable) type).getLowerBound();
      }
      case WILDCARD -> {
        label = "wildcard";
        upperBound = ((AnnotatedWildcardType) type).getExtendsBound();
        lowerBound = ((AnnotatedWildcardType) type).getSuperBound();
      }
      default -> throw new BugInCF("Type is not bounded.%ntype=%s%ntree=%s", type, tree);
    }

    checker.reportError(
        tree,
        "bound",
        label,
        type.toString(),
        upperBound.toString(true),
        lowerBound.toString(true));
    isValid = false;
  }

  protected void reportInvalidType(AnnotatedTypeMirror type, Tree p) {
    reportValidityResult("type.invalid", type, p);
  }

  /**
   * Reports an "annotations.on.use" error for the given type and tree.
   *
   * @param type the type with invalid annotations
   * @param p the tree where to report the error
   */
  protected void reportInvalidAnnotationsOnUse(AnnotatedTypeMirror type, Tree p) {
    reportValidityResultOnUnannotatedType("annotations.on.use", type, p);
  }

  @Override
  public Void visitDeclared(AnnotatedDeclaredType type, Tree tree) {
    if (visitedNodes.containsKey(type)) {
      return visitedNodes.get(type);
    }

    boolean skipChecks = checker.shouldSkipUses(type.getUnderlyingType().asElement());

    if (checkTopLevelDeclaredOrPrimitiveType && !skipChecks) {
      // Ensure that type use is a subtype of the element type
      // isValidUse determines the erasure of the types.

      AnnotationMirrorSet bounds = atypeFactory.getTypeDeclarationBounds(type.getUnderlyingType());

      AnnotatedDeclaredType elemType = type.deepCopy();
      elemType.clearPrimaryAnnotations();
      elemType.addAnnotations(bounds);

      if (!visitor.isValidUse(elemType, type, tree)) {
        reportInvalidAnnotationsOnUse(type, tree);
      }
    }
    // Set checkTopLevelDeclaredType to true, because the next time visitDeclared is called,
    // the type isn't the top level, so always do the check.
    checkTopLevelDeclaredOrPrimitiveType = true;

    if (TreeUtils.isClassTree(tree)) {
      visitedNodes.put(type, null);
      visitClassTypeParameters(type, (ClassTree) tree);
      return null;
    }

    /*
     * Try to reconstruct the ParameterizedTypeTree from the given tree.
     * TODO: there has to be a nicer way to do this...
     */
    TypeAndTree p = extractParameterizedTypeTree(tree, type);
    ParameterizedTypeTree typeArgTree = p.typeTree();
    type = p.type();

    boolean typeArgTreeIsWithin = false;
    if (typeArgTree == null) {
      typeArgTree = parameterizedTypeTreeWithin(type, tree);
      typeArgTreeIsWithin = typeArgTree != null;
    }

    scanOtherDeclaredPrefix(type, tree);

    if (typeArgTree == null) {
      ExpressionTree prefixTree = enclosingTypeTree(type, tree);
      if (prefixTree == null) {
        return super.visitDeclared(type, tree);
      }
      // Do not call super, which would scan the enclosing type with `tree` rather than with
      // `prefixTree`.
      visitedNodes.put(type, null);
      scanEnclosingType(type, prefixTree);
      scanAndReduce(type.getTypeArguments(), tree, null);
      return null;
    } // else

    // We put this here because we don't want to put it in visitedNodes before calling
    // super (in the else branch) because that would cause the super implementation
    // to detect that we've already visited type and to immediately return.
    visitedNodes.put(type, null);

    // We have a ParameterizedTypeTree -> visit it.

    visitParameterizedType(type, typeArgTree);

    // Validate the enclosing type, such as `@Tainted Outer<String>` in the return type
    // `@Tainted Outer<String>.Inner<Integer>[]`.  The scan of the type arguments below does not
    // reach the enclosing type.  In a class instance creation such as `new
    // Outer<String>.Inner<Integer>()`, the enclosing type is the type of the implicit receiver,
    // not the type that the prefix writes; `scanOtherDeclaredPrefix` already scanned the prefix.
    ExpressionTree prefixTree =
        tree instanceof NewClassTree ? null : enclosingTypeTree(type, typeArgTree);
    if (prefixTree != null) {
      scanEnclosingType(type, prefixTree);
    } else {
      // No tree writes the enclosing type, because it is implicit, as in `Inner<Integer>[]`, or
      // because the prefix is some other type, as when `Inner` is inherited.
      AnnotatedDeclaredType enclosingType = type.getEnclosingType();
      if (typeArgTreeIsWithin && enclosingType != null) {
        scan(enclosingType, tree);
      }
    }

    /*
     * Instead of calling super with the unchanged "tree", adapt the
     * second argument to be the corresponding type argument tree. This
     * ensures that the first and second parameter to this method always
     * correspond. visitDeclared is the only method that had this
     * problem.
     */
    List<? extends AnnotatedTypeMirror> tatypes = type.getTypeArguments();

    if (tatypes == null) {
      return null;
    }

    // May be zero for a "diamond" (inferred type args in constructor invocation).
    int numTypeArgs = typeArgTree.getTypeArguments().size();
    if (numTypeArgs != 0) {
      // TODO: this should be an equality, but in the past it failed with:
      //   daikon/Debug.java; message: size mismatch for type arguments:
      //   @NonNull Object and Class<?>
      // but I didn't manage to reduce it to a test case.
      assert tatypes.size() <= numTypeArgs || skipChecks
          : "size mismatch for type arguments: " + type + " and " + typeArgTree;

      for (int i = 0; i < tatypes.size(); ++i) {
        scan(tatypes.get(i), typeArgTree.getTypeArguments().get(i));
      }
    }

    // Don't call the super version, because it creates a mismatch
    // between the first and second parameters.
    // return super.visitDeclared(type, tree);

    return null;
  }

  /**
   * Returns the tree that writes the enclosing type of {@code type}, such as {@code Outer<@Nullable
   * String>} in {@code Outer<@Nullable String>.Inner}. A tree <em>writes</em> a type if the tree is
   * the source code that denotes the type, so the tree contains the annotations that the programmer
   * wrote on the type.
   *
   * <p>If the member class is inherited, as in {@code Sub<String>.Inner} where {@code Inner} is a
   * member of {@code Super}, a superclass of {@code Sub}, then the returned tree writes a subtype
   * of the enclosing type.
   *
   * <p>Returns null if {@code type} has no enclosing type; if {@code tree} does not contain a
   * member select that writes {@code type}, as for {@code Inner}, whose enclosing type is implicit;
   * if the prefix (the part before the last dot) is neither the enclosing type nor a subtype of it
   * (see {@link TreeUtils#prefixIsEnclosingTypeOrSubtype}), as for {@code java.util} in {@code
   * java.util.List}; if the member select is a field access rather than a type, as is {@code new
   * Outer().value}; or if {@code tree} is a class instance creation, as is {@code new
   * Outer<String>.Inner()} (see {@link #otherDeclaredPrefixTree}).
   *
   * @param type a declared type
   * @param tree the tree of {@code type}, such as a variable declaration, a type cast, or a type
   *     tree; can also be a tree whose element type (possibly within an array) is {@code type}
   * @return the tree that writes the enclosing type of {@code type} or a subtype of it, or null if
   *     there is none; a non-null result always denotes a declared type, never a package
   */
  private @Nullable ExpressionTree enclosingTypeTree(AnnotatedDeclaredType type, Tree tree) {
    AnnotatedDeclaredType enclosingType = type.getEnclosingType();
    if (enclosingType == null || tree instanceof NewClassTree) {
      return null;
    }
    MemberSelectTree memberSelectTree = memberSelectWriting(type, tree);
    if (memberSelectTree == null) {
      return null;
    }
    ExpressionTree prefixTree = memberSelectTree.getExpression();
    if (!TreeUtils.prefixIsEnclosingTypeOrSubtype(
        prefixTree, enclosingType.getUnderlyingType(), atypeFactory.types)) {
      return null;
    }
    return prefixTree;
  }

  /**
   * Returns the prefix of the member select within {@code tree} that writes {@code type}, if the
   * prefix is a declared type other than the enclosing type of {@code type} or a subtype of it. If
   * the member class is inherited, as in {@code Sub<@Nullable String>.Inner} where {@code Inner} is
   * a member of {@code Super} and {@code Sub} extends {@code Super}, then this method returns null,
   * because {@link #enclosingTypeTree} returns the prefix {@code Sub<@Nullable String>}.
   *
   * <p>If {@code tree} is a class instance creation without an enclosing expression, as is {@code
   * new Outer<@Nullable String>.Inner()}, this method returns the prefix even if it names the class
   * of the enclosing type or of a subtype of it, because the enclosing type of the instantiated
   * type is the type of the implicit receiver, such as {@code this}, not the type that the prefix
   * writes.
   *
   * @param type a declared type
   * @param tree the tree of {@code type}, as for {@link #enclosingTypeTree}
   * @return the prefix that writes a declared type other than the enclosing type of {@code type} or
   *     a subtype of it, or null if there is none
   */
  private @Nullable ExpressionTree otherDeclaredPrefixTree(AnnotatedDeclaredType type, Tree tree) {
    MemberSelectTree memberSelectTree = memberSelectWriting(type, tree);
    if (memberSelectTree == null) {
      return null;
    }
    ExpressionTree prefixTree = memberSelectTree.getExpression();
    TypeMirror prefixType = TreeUtils.typeOf(prefixTree);
    if (prefixType == null || prefixType.getKind() != TypeKind.DECLARED) {
      // The prefix is a package, as is `java.util` in `java.util.List`.
      return null;
    }
    if (!hasWrittenTypeArgumentsOrAnnotations(prefixTree)) {
      // The prefix has no type arguments or qualifiers to validate, as `Map` in `Map.Entry` does
      // not.
      return null;
    }
    AnnotatedDeclaredType enclosingType = type.getEnclosingType();
    if (!(tree instanceof NewClassTree)
        && enclosingType != null
        && TreeUtils.prefixIsEnclosingTypeOrSubtype(
            prefixTree, enclosingType.getUnderlyingType(), atypeFactory.types)) {
      return null;
    }
    return prefixTree;
  }

  /**
   * Returns true if {@code typeTree}, which writes a declared type, contains a type argument or a
   * type annotation, either of the type itself or of a prefix of it. For example, the result is
   * true for {@code Outer<String>.Inner} and {@code Outer.@Nullable Middle}, and false for {@code
   * java.util.Map}.
   *
   * @param typeTree a tree that writes a declared type
   * @return true if {@code typeTree} contains a type argument or a type annotation
   */
  private static boolean hasWrittenTypeArgumentsOrAnnotations(ExpressionTree typeTree) {
    Tree t = typeTree;
    while (true) {
      if (t instanceof ParameterizedTypeTree) {
        return true;
      } else if (t instanceof AnnotatedTypeTree annotatedTypeTree) {
        if (!annotatedTypeTree.getAnnotations().isEmpty()) {
          return true;
        }
        t = annotatedTypeTree.getUnderlyingType();
      } else if (t instanceof MemberSelectTree memberSelectTree) {
        t = memberSelectTree.getExpression();
      } else {
        return false;
      }
    }
  }

  /**
   * Returns the member select within {@code tree} that writes {@code type}, such as {@code
   * Outer<@Nullable String>.Inner}, or null if there is none.
   *
   * @param type a declared type
   * @param tree the tree of {@code type}, as for {@link #enclosingTypeTree}
   * @return the member select within {@code tree} that writes {@code type}, or null if there is
   *     none
   */
  private @Nullable MemberSelectTree memberSelectWriting(AnnotatedDeclaredType type, Tree tree) {
    Tree typeTree = declaredTypeTreeWithin(tree);
    if (typeTree instanceof ParameterizedTypeTree parameterizedTypeTree) {
      typeTree = parameterizedTypeTree.getType();
      if (typeTree instanceof AnnotatedTypeTree annotatedTypeTree) {
        typeTree = annotatedTypeTree.getUnderlyingType();
      }
    }
    if (!(typeTree instanceof MemberSelectTree memberSelectTree)
        // The member select is a field access, such as `new Outer().value`, whose prefix is not a
        // type.
        || !(TreeUtils.elementFromUse(memberSelectTree) instanceof TypeElement)
        // The member select writes some other type, as when `type` is a type argument and `tree`
        // writes the type that contains it.
        || !TypesUtils.isErasedSameType(
            TreeUtils.typeOf(memberSelectTree), writtenType(type, tree), atypeFactory.types)) {
      return null;
    }
    return memberSelectTree;
  }

  /**
   * Returns the Java type that {@code tree} writes for {@code type}. That is {@code type} itself,
   * except for a class instance creation with a class body, as {@code new Outer<String>.Inner()
   * {}}: its type is an anonymous class, but it writes the type of its identifier, {@code
   * Outer<String>.Inner}.
   *
   * @param type a declared type
   * @param tree the tree of {@code type}, as for {@link #enclosingTypeTree}
   * @return the Java type that {@code tree} writes for {@code type}
   */
  private static TypeMirror writtenType(AnnotatedDeclaredType type, Tree tree) {
    if (tree instanceof NewClassTree newClassTree && newClassTree.getClassBody() != null) {
      return TreeUtils.typeOf(newClassTree.getIdentifier());
    }
    return type.getUnderlyingType();
  }

  /**
   * Issues an error for each defect in the type written by the prefix of the member select within
   * {@code tree} that writes {@code type}, if that prefix is a declared type other than the
   * enclosing type of {@code type}; see {@link #otherDeclaredPrefixTree}. The prefix is validated
   * as a separate written type, because it is not part of {@code type}.
   *
   * @param type a declared type
   * @param tree the tree of {@code type}, as for {@link #enclosingTypeTree}
   */
  private void scanOtherDeclaredPrefix(AnnotatedDeclaredType type, Tree tree) {
    ExpressionTree prefixTree = otherDeclaredPrefixTree(type, tree);
    if (prefixTree == null) {
      return;
    }
    AnnotatedTypeMirror prefixType = atypeFactory.getAnnotatedTypeFromTypeTree(prefixTree);
    // The structural check in `isValid` did not see the prefix, which is not part of `type`.
    List<DiagMessage> diagMessages = isValidStructurally(qualHierarchy, prefixType);
    if (!diagMessages.isEmpty()) {
      for (DiagMessage d : diagMessages) {
        checker.report(prefixTree, d);
      }
      isValid = false;
      return;
    }
    scan(prefixType, prefixTree);
  }

  /**
   * Returns the parameterized type tree within {@code tree} that writes {@code type}, or null if
   * there is none. {@link #extractParameterizedTypeTree} finds the parameterized type tree in most
   * trees; this method also finds it within an array type, such as {@code List<String>} in {@code
   * List<String>[] a}, and within a type cast, such as {@code List<String>} in {@code
   * (List<String>) o}.
   *
   * @param type a declared type
   * @param tree the tree of {@code type}, such as a variable declaration, a type cast, or a type
   *     tree; can also be a tree whose element type (possibly within an array) is {@code type}
   * @return the parameterized type tree within {@code tree} that writes {@code type}, or null if
   *     there is none
   */
  private @Nullable ParameterizedTypeTree parameterizedTypeTreeWithin(
      AnnotatedDeclaredType type, Tree tree) {
    if (declaredTypeTreeWithin(tree) instanceof ParameterizedTypeTree parameterizedTypeTree
        && writesType(parameterizedTypeTree, type)) {
      return parameterizedTypeTree;
    }
    return null;
  }

  /**
   * Returns true if {@code typeTree} can write {@code type}: that is, if the two have the same
   * erasure and the same number of type arguments. A tree with no type arguments, such as the
   * diamond {@code ArrayList<>}, can write a type with any number of type arguments. For example,
   * {@code Bar<String>} cannot write {@code Map<K, V>}, which the validator can reach with that
   * tree while it scans a type that the tree does not write, such as the bound of a type variable.
   *
   * @param typeTree a parameterized type tree
   * @param type a declared type
   * @return true if {@code typeTree} can write {@code type}
   */
  private boolean writesType(ParameterizedTypeTree typeTree, AnnotatedDeclaredType type) {
    int numTypeArgs = typeTree.getTypeArguments().size();
    return (numTypeArgs == 0 || numTypeArgs == type.getTypeArguments().size())
        && TypesUtils.isErasedSameType(
            TreeUtils.typeOf(typeTree), type.getUnderlyingType(), atypeFactory.types);
  }

  /**
   * Returns the parameterized type tree or member select tree that {@code tree} contains as its
   * declared type, or null if there is none. This method looks through a variable declaration to
   * its type, a method declaration to its return type, a type cast to its type, an annotated type
   * to its underlying type, an array type to its component type, an unqualified class instance
   * creation to the type that it instantiates, and an array creation to its element type. For
   * example, for the variable declaration {@code List<String> @Nullable [] a}, this method returns
   * {@code List<String>}; for the type cast {@code (Outer<String>.Inner) o} and for {@code new
   * Outer<String>.Inner()}, it returns {@code Outer<String>.Inner}; and for the array creation
   * {@code new Outer<?>.Inner[0]}, it returns {@code Outer<?>.Inner}.
   *
   * @param tree a tree
   * @return the parameterized type tree or member select tree within {@code tree}, or null if there
   *     is none
   */
  private static @Nullable Tree declaredTypeTreeWithin(Tree tree) {
    Tree typeTree = tree;
    while (true) {
      if (typeTree instanceof ParameterizedTypeTree || typeTree instanceof MemberSelectTree) {
        return typeTree;
      } else if (typeTree instanceof VariableTree variableTree) {
        typeTree = writtenTypeTree(variableTree);
      } else if (typeTree instanceof MethodTree methodTree) {
        typeTree = methodTree.getReturnType();
      } else if (typeTree instanceof TypeCastTree typeCastTree) {
        typeTree = typeCastTree.getType();
      } else if (typeTree instanceof AnnotatedTypeTree annotatedTypeTree) {
        typeTree = annotatedTypeTree.getUnderlyingType();
      } else if (typeTree instanceof ArrayTypeTree arrayTypeTree) {
        typeTree = arrayTypeTree.getType();
      } else if (typeTree instanceof NewClassTree newClassTree
          // In `outer.new Inner()`, the receiver `outer` is an expression, not a written type.
          && newClassTree.getEnclosingExpression() == null) {
        typeTree = newClassTree.getIdentifier();
      } else if (typeTree instanceof NewArrayTree newArrayTree) {
        // The element type is null for an array initializer that does not write a type, as is
        // `{a, b}` in `Object[] arr = {a, b};`.
        typeTree = newArrayTree.getType();
      } else {
        // `typeTree` is null, as for the return type of a constructor or for an array initializer
        // that does not write a type, or `typeTree` is some other tree.
        return null;
      }
    }
  }

  /**
   * Issues an error, at {@code prefixTree} or one of its subtrees, for each defect in the enclosing
   * type of {@code type}. For example, if the type parameter of {@code Outer} has the upper bound
   * {@code @NonNull Object}, then for {@code Outer<@Nullable String>.Inner} this method issues a
   * "type.argument" error at {@code @Nullable String}. If the member class is inherited, the errors
   * are about the type that {@code prefixTree} writes, which is a subtype of the enclosing type.
   *
   * @param type a declared type
   * @param prefixTree the tree that writes the enclosing type of {@code type} or a subtype of it,
   *     as returned by {@link #enclosingTypeTree}
   */
  private void scanEnclosingType(AnnotatedDeclaredType type, ExpressionTree prefixTree) {
    @SuppressWarnings("nullness:assignment") // non-null because enclosingTypeTree returned non-null
    @NonNull AnnotatedDeclaredType enclosingType = type.getEnclosingType();
    if (TypesUtils.isErasedSameType(
        TreeUtils.typeOf(prefixTree), enclosingType.getUnderlyingType(), atypeFactory.types)) {
      scan(enclosingType, prefixTree);
    } else {
      // The inner class is inherited, as in `Sub<String>.Inner` where `Inner` is a member of
      // `Super`, a superclass of `Sub`.  The enclosing type is `Super<String>`, but the tree
      // writes `Sub<String>`.
      AnnotatedTypeMirror prefixType = atypeFactory.getAnnotatedTypeFromTypeTree(prefixTree);
      // The structural check in `isValid` did not see the type arguments of `Sub`, which the
      // enclosing type lacks, so check the type that the tree writes structurally here.
      List<DiagMessage> diagMessages = isValidStructurally(qualHierarchy, prefixType);
      if (!diagMessages.isEmpty()) {
        for (DiagMessage d : diagMessages) {
          checker.report(prefixTree, d);
        }
        isValid = false;
        return;
      }
      scan(prefixType, prefixTree);
    }
  }

  /**
   * Returns the type tree that the programmer wrote for {@code variableTree}, or null if there is
   * none. For a variable declared with {@code var} or an implicitly typed lambda parameter, javac
   * synthesizes a type tree from the inferred type; this method returns null for such a variable,
   * so that the validator does not report an error at a type that the programmer did not write.
   *
   * @param variableTree a variable declaration
   * @return the type tree that the programmer wrote for {@code variableTree}, or null if there is
   *     none
   */
  private static @Nullable Tree writtenTypeTree(VariableTree variableTree) {
    if (TreeUtils.isVariableTreeDeclaredUsingVar(variableTree)) {
      return null;
    }
    // Some versions of javac give the synthesized type tree of an implicitly typed lambda
    // parameter no source position, which `isVariableTreeDeclaredUsingVar` recognizes.  Others give
    // it the position of the variable's name, which a type that the programmer wrote precedes.
    JCVariableDecl variableDecl = (JCVariableDecl) variableTree;
    if (variableDecl.vartype != null && variableDecl.vartype.pos == variableDecl.pos) {
      return null;
    }
    return variableTree.getType();
  }

  /**
   * Visits the type parameters of a class tree.
   *
   * @param type type of {@code tree}
   * @param tree a class tree
   */
  protected void visitClassTypeParameters(AnnotatedDeclaredType type, ClassTree tree) {
    for (int i = 0, size = type.getTypeArguments().size(); i < size; i++) {
      AnnotatedTypeVariable typeParameter = (AnnotatedTypeVariable) type.getTypeArguments().get(i);
      TypeParameterTree typeParameterTree = tree.getTypeParameters().get(i);
      scan(typeParameter, typeParameterTree);
    }
  }

  /**
   * Visits type parameter bounds.
   *
   * @param typeParameter type of {@code typeParameterTree}
   * @param typeParameterTree a type parameter tree
   */
  protected void visitTypeParameterBounds(
      AnnotatedTypeVariable typeParameter, TypeParameterTree typeParameterTree) {
    List<? extends Tree> boundTrees = typeParameterTree.getBounds();
    if (boundTrees.size() == 1) {
      scan(typeParameter.getUpperBound(), boundTrees.get(0));
    } else if (boundTrees.isEmpty()) {
      // The upper bound is implicitly Object
      scan(typeParameter.getUpperBound(), typeParameterTree);
    } else {
      AnnotatedIntersectionType intersectionType =
          (AnnotatedIntersectionType) typeParameter.getUpperBound();
      for (int j = 0; j < intersectionType.getBounds().size(); j++) {
        scan(intersectionType.getBounds().get(j), boundTrees.get(j));
      }
    }
  }

  /**
   * A type and its {@link ParameterizedTypeTree}.
   *
   * @param type the type of {@code typeTree}, or the type that was searched if {@code typeTree} is
   *     null
   * @param typeTree a parameterized type tree, or null if there is none
   */
  private record TypeAndTree(
      AnnotatedDeclaredType type, @Nullable ParameterizedTypeTree typeTree) {}

  /**
   * If {@code tree} has a {@link ParameterizedTypeTree}, then the tree and its type are returned.
   * Otherwise null and {@code type} are returned.
   *
   * @param tree tree to search
   * @param type type to return if no {@code ParameterizedTypeTree} is found
   * @return if {@code tree} has a {@code ParameterizedTypeTree}, then returns the tree and its
   *     type. Otherwise, returns null and {@code type}.
   */
  private TypeAndTree extractParameterizedTypeTree(Tree tree, AnnotatedDeclaredType type) {
    ParameterizedTypeTree typeargtree = null;

    switch (tree.getKind()) {
      case VARIABLE -> {
        Tree lt = writtenTypeTree((VariableTree) tree);
        if (lt instanceof ParameterizedTypeTree ptt) {
          typeargtree = ptt;
        }
        // else System.out.println("Found a: " + lt);
      }
      case PARAMETERIZED_TYPE -> {
        ParameterizedTypeTree ptt = (ParameterizedTypeTree) tree;
        if (writesType(ptt, type)) {
          typeargtree = ptt;
        }
      }
      case NEW_CLASS -> {
        NewClassTree nct = (NewClassTree) tree;
        ExpressionTree nctid = nct.getIdentifier();
        if (nctid instanceof ParameterizedTypeTree ptt) {
          typeargtree = ptt;
          /*
           * This is quite tricky... for anonymous class instantiations,
           * the type at this point has no type arguments. By doing the
           * following, we get the type arguments again.
           */
          type = (AnnotatedDeclaredType) atypeFactory.getAnnotatedType(typeargtree);
        }
      }
      case ANNOTATED_TYPE -> {
        AnnotatedTypeTree tr = (AnnotatedTypeTree) tree;
        ExpressionTree undtr = tr.getUnderlyingType();
        if (undtr instanceof ParameterizedTypeTree ptt) {
          typeargtree = ptt;
        } else if (undtr instanceof IdentifierTree) {
          // @Something D -> Nothing to do
        } else {
          // TODO: add more test cases to ensure that nested types are
          // handled correctly,
          // e.g. @Nullable() List<@Nullable Object>[][]
          TypeAndTree p = extractParameterizedTypeTree(undtr, type);
          typeargtree = p.typeTree();
          type = p.type();
        }
      }
      case IDENTIFIER,
          ARRAY_TYPE,
          NEW_ARRAY,
          MEMBER_SELECT,
          UNBOUNDED_WILDCARD,
          EXTENDS_WILDCARD,
          SUPER_WILDCARD,
          TYPE_PARAMETER -> {} // Nothing to do.
      case METHOD -> {
        // If a MethodTree is passed, it's just the return type that is validated.
        // See BaseTypeVisitor#validateTypeOf.
        MethodTree methodTree = (MethodTree) tree;
        if (methodTree.getReturnType() instanceof ParameterizedTypeTree) {
          typeargtree = (ParameterizedTypeTree) methodTree.getReturnType();
        }
      }
      default -> {} // The parameterized type is the result of some expression tree.
        // No need to do anything further.
    }

    return new TypeAndTree(type, typeargtree);
  }

  @Override
  public Void visitPrimitive(AnnotatedPrimitiveType type, Tree tree) {
    if (!checkTopLevelDeclaredOrPrimitiveType
        || checker.shouldSkipUses(type.getUnderlyingType().toString())) {
      return super.visitPrimitive(type, tree);
    }

    if (!visitor.isValidUse(type, tree)) {
      reportInvalidAnnotationsOnUse(type, tree);
    }

    return super.visitPrimitive(type, tree);
  }

  @Override
  public Void visitArray(AnnotatedArrayType type, Tree tree) {
    AnnotatedTypeMirror comp = AnnotatedTypes.innermostComponentType(type);

    if (comp.getKind() == TypeKind.DECLARED
        && checker.shouldSkipUses(((AnnotatedDeclaredType) comp).getUnderlyingType().asElement())) {
      return super.visitArray(type, tree);
    }

    if (!visitor.isValidUse(type, tree)) {
      reportInvalidAnnotationsOnUse(type, tree);
    }

    return super.visitArray(type, tree);
  }

  /**
   * Issues an error for each defect in a bound of {@code type}. If {@code tree} contains the tree
   * that writes the intersection {@code type}, as in the cast {@code (Strict<@Nullable String> &
   * Runnable) o}, then scans each bound with the tree that writes it, so each error is at the tree
   * that writes the defect. For example, if the type parameter of {@code Strict} has the upper
   * bound {@code @NonNull Object}, then for that cast this method issues a "type.argument" error at
   * {@code @Nullable String}. Otherwise, scans each bound with {@code tree}.
   *
   * @param type an intersection type
   * @param tree the tree of {@code type}, such as a type cast or a type tree
   * @return null
   */
  @Override
  public Void visitIntersection(AnnotatedIntersectionType type, Tree tree) {
    if (visitedNodes.containsKey(type)) {
      return visitedNodes.get(type);
    }
    IntersectionTypeTree intersectionTree = intersectionTypeTreeWithin(tree);
    if (intersectionTree == null) {
      return super.visitIntersection(type, tree);
    }
    visitedNodes.put(type, defaultResult);
    List<? extends Tree> boundTrees = intersectionTree.getBounds();
    for (AnnotatedTypeMirror bound : type.getBounds()) {
      Tree boundTree = tree;
      // Java forbids an intersection type that names the same class or interface twice, so the
      // erasure of a bound determines which bound tree writes it.
      for (Tree bt : boundTrees) {
        if (TypesUtils.isErasedSameType(
            TreeUtils.typeOf(bt), bound.getUnderlyingType(), atypeFactory.types)) {
          boundTree = bt;
          break;
        }
      }
      scan(bound, boundTree);
    }
    visitedNodes.put(type, defaultResult);
    return null;
  }

  /**
   * Returns the intersection type tree within {@code tree}, found by looking through annotated
   * types and type casts; or null if there is none.
   *
   * @param tree a tree
   * @return the intersection type tree within {@code tree}, or null if there is none
   */
  private static @Nullable IntersectionTypeTree intersectionTypeTreeWithin(Tree tree) {
    Tree typeTree = tree;
    while (!(typeTree instanceof IntersectionTypeTree)) {
      if (typeTree instanceof AnnotatedTypeTree annotatedTypeTree) {
        typeTree = annotatedTypeTree.getUnderlyingType();
      } else if (typeTree instanceof TypeCastTree typeCastTree) {
        typeTree = typeCastTree.getType();
      } else {
        return null;
      }
    }
    return (IntersectionTypeTree) typeTree;
  }

  /**
   * Checks that the annotations on the type arguments supplied to a type or a method invocation are
   * within the bounds of the type variables as declared, and issues the "type.argument" error if
   * they are not.
   *
   * @param type the type to check
   * @param tree the type's tree
   */
  protected Void visitParameterizedType(AnnotatedDeclaredType type, ParameterizedTypeTree tree) {
    // System.out.printf("TypeValidator.visitParameterizedType: type: %s, tree: %s%n", type,
    // tree);

    if (TreeUtils.isDiamondTree(tree)) {
      return null;
    }

    TypeElement element = (TypeElement) type.getUnderlyingType().asElement();
    if (checker.shouldSkipUses(element)) {
      return null;
    }

    AnnotatedDeclaredType capturedType =
        (AnnotatedDeclaredType) atypeFactory.applyCaptureConversion(type);
    List<AnnotatedTypeParameterBounds> bounds =
        atypeFactory.typeVariablesFromUse(capturedType, element);

    visitor.checkTypeArguments(
        tree,
        bounds,
        capturedType.getTypeArguments(),
        tree.getTypeArguments(),
        element.getSimpleName(),
        element.getTypeParameters());

    @SuppressWarnings(
        "interning:not.interned") // applyCaptureConversion returns the passed type if type
    // does not have wildcards.
    boolean hasCapturedTypeVariables = capturedType != type;
    if (!hasCapturedTypeVariables) {
      return null;
    }

    // Check that the extends bound of the captured type variable is a subtype of the
    // extends bound of the wildcard.
    int numTypeArgs = capturedType.getTypeArguments().size();
    // First create a mapping from captured type variable to its wildcard.
    Map<TypeVariable, AnnotatedTypeMirror> typeVarToWildcard =
        ArrayMap.newArrayMapOrHashMap(numTypeArgs);
    for (int i = 0; i < numTypeArgs; i++) {
      AnnotatedTypeMirror captureTypeArg = capturedType.getTypeArguments().get(i);
      if (TypesUtils.isCapturedTypeVariable(captureTypeArg.getUnderlyingType())
          && type.getTypeArguments().get(i).getKind() == TypeKind.WILDCARD) {
        AnnotatedTypeVariable capturedTypeVar = (AnnotatedTypeVariable) captureTypeArg;
        AnnotatedWildcardType wildcard = (AnnotatedWildcardType) type.getTypeArguments().get(i);
        typeVarToWildcard.put(capturedTypeVar.getUnderlyingType(), wildcard);
      }
    }

    TypeHierarchy hierarchy = atypeFactory.getTypeHierarchy();
    for (int i = 0; i < numTypeArgs; i++) {
      AnnotatedTypeMirror captureTypeArg = capturedType.getTypeArguments().get(i);
      if (type.getTypeArguments().get(i).getKind() == TypeKind.WILDCARD) {
        AnnotatedWildcardType wildcard = (AnnotatedWildcardType) type.getTypeArguments().get(i);
        AnnotatedTypeMirror extendsBound = wildcard.getExtendsBound();
        if (TypesUtils.isCapturedTypeVariable(captureTypeArg.getUnderlyingType())) {
          AnnotatedTypeVariable capturedTypeVar = (AnnotatedTypeVariable) captureTypeArg;
          // Substitute the captured type variables with their wildcards. Without
          // this, the isSubtype check crashes because wildcards aren't comparable
          // with type variables.
          AnnotatedTypeMirror upperBound = capturedTypeVar.getUpperBound();
          AnnotatedTypeMirror captureTypeVarUB =
              atypeFactory
                  .getTypeVarSubstitutor()
                  .substituteWithoutCopyingTypeArguments(typeVarToWildcard, upperBound);
          if (!hierarchy.isSubtype(captureTypeVarUB, extendsBound)) {
            checker.reportError(
                tree.getTypeArguments().get(i),
                "type.argument",
                element.getTypeParameters().get(i),
                element.getSimpleName(),
                extendsBound,
                upperBound);
          }
        } else if (AnnotatedTypes.hasExplicitSuperBound(wildcard)) {
          // If the super bound of the wildcard is the same as the upper bound of the
          // type parameter, then javac uses the bound rather than creating a fresh
          // type variable.
          // (See https://bugs.openjdk.org/browse/JDK-8054309.)
          // In this case, the Checker Framework uses the annotations on the super
          // bound of the wildcard and ignores the annotations on the extends bound.
          // For example, Set<@1 ? super @2 Object> will collapse into Set<@2 Object>.
          // So, issue a warning if the annotations on the extends bound are not the
          // same as the annotations on the super bound.
          AnnotatedTypeMirror superBound = wildcard.getSuperBound();
          if (!hierarchy.equalsShallowEffective(superBound, extendsBound)) {
            checker.reportError(
                tree.getTypeArguments().get(i), "super.wildcard", superBound, extendsBound);
          }
        }
      }
    }

    return null;
  }

  @Override
  public Void visitTypeVariable(AnnotatedTypeVariable type, Tree tree) {
    if (visitedNodes.containsKey(type)) {
      return visitedNodes.get(type);
    }

    if (type.isDeclaration() && !areBoundsValid(type.getUpperBound(), type.getLowerBound())) {
      reportInvalidBounds(type, tree);
    }
    AnnotatedTypeVariable useOfTypeVar = type.asUse();
    if (tree instanceof TypeParameterTree typeParameterTree) {
      visitedNodes.put(useOfTypeVar, defaultResult);
      visitTypeParameterBounds(useOfTypeVar, typeParameterTree);
      visitedNodes.put(useOfTypeVar, defaultResult);
      return null;
    }
    return super.visitTypeVariable(useOfTypeVar, tree);
  }

  @Override
  public Void visitWildcard(AnnotatedWildcardType type, Tree tree) {
    if (visitedNodes.containsKey(type)) {
      return visitedNodes.get(type);
    }

    if (!areBoundsValid(type.getExtendsBound(), type.getSuperBound())) {
      reportInvalidBounds(type, tree);
    }

    Tree wildcardTree = tree;
    if (wildcardTree instanceof AnnotatedTypeTree annotatedTypeTree) {
      wildcardTree = annotatedTypeTree.getUnderlyingType();
    }
    if (!(wildcardTree instanceof WildcardTree wt) || wt.getBound() == null) {
      // Not a wildcard tree, or an unbounded wildcard, which has no bound tree.
      return super.visitWildcard(type, tree);
    }
    Tree boundTree = wt.getBound();
    boolean isSuper = wildcardTree.getKind() == Tree.Kind.SUPER_WILDCARD;
    // The validator scans a type that no tree writes, such as the implicit extends bound of a
    // super wildcard or a bound of a type variable, with the tree of a type that contains it, which
    // can be a wildcard tree that writes a different wildcard.
    AnnotatedTypeMirror explicitBound = isSuper ? type.getSuperBound() : type.getExtendsBound();
    if (!TypesUtils.isErasedSameType(
        TreeUtils.typeOf(boundTree), explicitBound.getUnderlyingType(), atypeFactory.types)) {
      return super.visitWildcard(type, tree);
    }

    // Scan the explicit bound with its own tree, so that the tree corresponds to the type.  For
    // example, if the type parameter of `Strict` has the upper bound `@NonNull Object`, then
    // scanning `Strict<@Nullable String>` in `List<? extends Strict<@Nullable String>>` with its
    // own tree issues a "type.argument" error at `@Nullable String`.
    visitedNodes.put(type, defaultResult);
    scan(type.getExtendsBound(), isSuper ? tree : boundTree);
    scan(type.getSuperBound(), isSuper ? boundTree : tree);
    scanEnclosingTypeOfBound(explicitBound, boundTree);
    visitedNodes.put(type, defaultResult);
    return null;
  }

  /**
   * Issues an error for each defect in the enclosing type of {@code bound}, the explicit bound of a
   * wildcard, if {@code boundTree} is a parameterized type tree. For example, for the wildcard
   * {@code ? extends @Tainted Outer<String>.Inner<Integer>}, this method validates {@code @Tainted
   * Outer<String>}. When {@link #visitDeclared} scans a declared type with the parameterized type
   * tree that writes it, it scans only the type arguments, not the enclosing type.
   *
   * @param bound the explicit bound of a wildcard
   * @param boundTree the tree that writes {@code bound}
   */
  private void scanEnclosingTypeOfBound(AnnotatedTypeMirror bound, Tree boundTree) {
    if (!(bound instanceof AnnotatedDeclaredType declaredBound)) {
      return;
    }
    AnnotatedDeclaredType enclosingType = declaredBound.getEnclosingType();
    if (enclosingType == null) {
      return;
    }
    Tree typeTree = boundTree;
    if (typeTree instanceof AnnotatedTypeTree annotatedTypeTree) {
      typeTree = annotatedTypeTree.getUnderlyingType();
    }
    if (!(typeTree instanceof ParameterizedTypeTree parameterizedTypeTree)) {
      // `visitDeclared` scans the enclosing type of a bound that some other tree writes, as is the
      // member select `Outer<String>.Inner`.
      return;
    }
    // Report each error at the tree that writes the enclosing type, if there is one.
    Tree enclosingTypeTree = boundTree;
    Tree clazz = parameterizedTypeTree.getType();
    if (clazz instanceof AnnotatedTypeTree annotatedTypeTree) {
      clazz = annotatedTypeTree.getUnderlyingType();
    }
    if (clazz instanceof MemberSelectTree memberSelectTree) {
      ExpressionTree prefixTree = memberSelectTree.getExpression();
      TypeMirror prefixType = TreeUtils.typeOf(prefixTree);
      // The prefix might be a package, or a subclass of the enclosing type that inherits the
      // member type.
      if (prefixType != null
          && prefixType.getKind() == TypeKind.DECLARED
          && TypesUtils.isErasedSameType(
              prefixType, enclosingType.getUnderlyingType(), atypeFactory.types)) {
        enclosingTypeTree = prefixTree;
      }
    }
    scan(enclosingType, enclosingTypeTree);
  }

  /**
   * Returns true if the effective annotations on the upperBound are above (or equal to) those on
   * the lowerBound.
   *
   * @param upperBound the upper bound to check
   * @param lowerBound the lower bound to check
   * @return true if the effective annotations on the upperBound are above (or equal to) those on
   *     the lowerBound
   */
  public boolean areBoundsValid(AnnotatedTypeMirror upperBound, AnnotatedTypeMirror lowerBound) {
    AnnotationMirrorSet upperBoundAnnos =
        AnnotatedTypes.findEffectiveAnnotations(qualHierarchy, upperBound);
    AnnotationMirrorSet lowerBoundAnnos =
        AnnotatedTypes.findEffectiveAnnotations(qualHierarchy, lowerBound);

    if (upperBoundAnnos.size() == lowerBoundAnnos.size()) {
      return atypeFactory.getTypeHierarchy().isSubtypeShallowEffective(lowerBound, upperBound);
    } else {
      // When upperBoundAnnos.size() != lowerBoundAnnos.size() one of the two bound types will
      // be reported as invalid.  Therefore, we do not do any other comparisons nor do we
      // report a bound.
      return true;
    }
  }
}
