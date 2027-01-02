package org.checkerframework.afu.annotator.tests;

import java.io.Serializable;
import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import java.util.Date;

// This test ensures that an annotation is inserted even if an enclosing class or method has the
// same annotation, but is not inserted if it is already present.
@EnclosingA
public class DuplicateAnnotationEnclosing {

  @EnclosingA
  class Clauses<T extends Number> extends Date implements Serializable {}

  @EnclosingA
  class ImplicitExtends {}

  @EnclosingA // a comment that contains "class"
  static /* another comment */ class ImplicitExtendsComments {}

  class ImplicitExtendsNoModifiers {}

  @EnclosingA
  class PresentClauses extends @EnclosingA Date implements @EnclosingA Serializable {}

  interface Member {}

  @EnclosingA
  interface PresentMember {}

  @EnclosingA
  <T extends Number, U> void bounds(T t, U u) {}

  @EnclosingA
  <T extends @EnclosingA Number> void presentBound(T t) {}

  @EnclosingA
  Object presentReturn() {
    return null;
  }
}

@Target({ElementType.TYPE, ElementType.METHOD, ElementType.TYPE_USE})
@interface EnclosingA {}
