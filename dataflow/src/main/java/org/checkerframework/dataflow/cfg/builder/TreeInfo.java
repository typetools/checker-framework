package org.checkerframework.dataflow.cfg.builder;

import javax.lang.model.type.TypeMirror;

/** A tuple with 4 named elements. */
/*package-private*/ interface TreeInfo {
  /**
   * Returns true if unboxing conversion applies to this. See {@link
   * org.checkerframework.javacutil.TypesUtils#boxedPrimitiveForUnboxing}.
   *
   * @return true if unboxing conversion applies to this
   */
  boolean isUnboxable();

  /**
   * Returns true if this is a primitive numeric type, or a type that unboxing conversion converts
   * to one.
   *
   * @return true if this is a primitive numeric type, or a type that unboxing conversion converts
   *     to one
   */
  boolean isNumericAfterUnboxing();

  /**
   * Returns true if the tree's type is {@code boolean}, or a type that unboxing conversion converts
   * to {@code boolean}, such as {@code Boolean} or {@code T extends Boolean}.
   *
   * @return true if the tree's type is {@code boolean}, or a type that unboxing conversion converts
   *     to {@code boolean}
   */
  boolean isBooleanAfterUnboxing();

  /**
   * Returns the unboxed type that this wraps.
   *
   * @return the unboxed type that this wraps
   */
  TypeMirror unboxedType();
}
