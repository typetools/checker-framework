package org.checkerframework.framework.type;

import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Types;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.interning.qual.EqualsMethod;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.javacutil.TypesUtils;

/**
 * Compares annotated types like {@link AnnotatedTypeMirror#equals}, except in three ways:
 *
 * <ul>
 *   <li>This class compares underlying types with javac's {@link Types#isSameType} rather than by
 *       reference. Substitution, such as substituting a receiver's type arguments into the type of
 *       a method of a generic class, creates new javac types each time.
 *   <li>This class compares type variables other than captured type variables with {@link
 *       TypesUtils#areSame(TypeVariable, TypeVariable)}, because substitution can create a new copy
 *       of a method's type variable. (This class compares the bounds of type variables separately,
 *       as component types.)
 *   <li>This class compares the enclosing types of declared types, such as {@code Outer<@Nullable
 *       String>} in {@code Outer<@Nullable String>.Inner}.
 * </ul>
 *
 * This class compares primary annotations on every component type, so annotated types that differ
 * in any qualifier are not the same. The exception is that an instance can be created that ignores
 * the primary annotations of enclosing types; see {@link
 * #SameTypeAtmComparer(ProcessingEnvironment, boolean)}.
 *
 * <p>An instance is not reentrant: do not call {@link #visit} on an instance while another call to
 * {@link #visit} on the same instance is running.
 */
public class SameTypeAtmComparer extends EqualityAtmComparer {
  /** The javac type utilities. */
  private final Types types;

  /** True if this ignores the primary annotations of enclosing types. */
  private final boolean ignoreEnclosingPrimaryAnnotations;

  /**
   * Creates a SameTypeAtmComparer that compares the primary annotations of enclosing types.
   *
   * @param env the processing environment
   */
  public SameTypeAtmComparer(ProcessingEnvironment env) {
    this(env, false);
  }

  /**
   * Creates a SameTypeAtmComparer.
   *
   * @param env the processing environment
   * @param ignoreEnclosingPrimaryAnnotations if true, ignore the primary annotations of enclosing
   *     types, such as {@code @A} in {@code @A Outer<@B String>.Inner}, but not the annotations
   *     nested in them, such as {@code @B}
   */
  public SameTypeAtmComparer(ProcessingEnvironment env, boolean ignoreEnclosingPrimaryAnnotations) {
    this.types = Types.instance(((JavacProcessingEnvironment) env).getContext());
    this.ignoreEnclosingPrimaryAnnotations = ignoreEnclosingPrimaryAnnotations;
  }

  @Override
  @EqualsMethod // to make Interning Checker permit the == comparison
  protected boolean compare(AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
    if (type1 == type2) {
      return true;
    }
    if (type1 == null || type2 == null) {
      return false;
    }
    TypeMirror underlying1 = type1.getUnderlyingType();
    TypeMirror underlying2 = type2.getUnderlyingType();
    boolean sameUnderlyingType;
    if (underlying1 instanceof TypeVariable typeVar1
        && underlying2 instanceof TypeVariable typeVar2
        && !TypesUtils.isCapturedTypeVariable(typeVar1)
        && !TypesUtils.isCapturedTypeVariable(typeVar2)) {
      sameUnderlyingType = TypesUtils.areSame(typeVar1, typeVar2);
    } else {
      sameUnderlyingType = types.isSameType((Type) underlying1, (Type) underlying2);
    }
    return sameUnderlyingType && arePrimaryAnnosEqual(type1, type2);
  }

  /**
   * Compares the type arguments and also the enclosing types of two declared types. The superclass
   * does not compare enclosing types, whose primary annotations can differ.
   */
  @Override
  @SuppressWarnings({
    "nullness:return", // like the superclass, returns null for a pair whose visit is in progress
    "nullness:argument" // scan() accepts a null type, such as an absent enclosing type
  })
  public Boolean visitDeclared_Declared(
      AnnotatedDeclaredType type1, AnnotatedDeclaredType type2, Void v) {
    if (visited.contains(type1, type2)) {
      return visited.getResult(type1, type2);
    }
    Boolean r = super.visitDeclared_Declared(type1, type2, v);
    AnnotatedDeclaredType enclosing1 = type1.getEnclosingType();
    AnnotatedDeclaredType enclosing2 = type2.getEnclosingType();
    if (ignoreEnclosingPrimaryAnnotations && enclosing1 != null && enclosing2 != null) {
      // Do not call scan(), which compares primary annotations.  It also compares the underlying
      // types, but those of the enclosing types are the same because those of `type1` and `type2`
      // are.
      return reduce(visitDeclared_Declared(enclosing1, enclosing2, v), r);
    }
    // scan() treats two absent enclosing types as equal.
    return scanAndReduce(enclosing1, enclosing2, v, r);
  }
}
