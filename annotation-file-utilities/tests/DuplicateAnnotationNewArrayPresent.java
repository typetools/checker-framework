package org.checkerframework.afu.annotator.tests;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import java.util.List;

// This test ensures that an annotation is not inserted on the element type or the dimension of an
// array creation expression that already has the annotation, but is inserted on each other part.
public class DuplicateAnnotationNewArrayPresent {

  Object element() {
    return new @NewArrayA Object[1];
  }

  @NewArrayA
  Object elementAndEnclosing() {
    return new @NewArrayA Object[1];
  }

  @NewArrayA
  Object enclosing() {
    return new Object[1];
  }

  Object dimension() {
    return new Object @NewArrayA [1];
  }

  Object generic() {
    return new @NewArrayA List<?>[1];
  }

  Object qualified() {
    return new java.util.@NewArrayA List[1];
  }

  Object firstOfTwo() {
    return new Object @NewArrayA [1][2];
  }

  Object secondOfTwo() {
    return new Object[1] @NewArrayA [2];
  }

  Object secondWithoutSize() {
    return new Object[1] @NewArrayA [];
  }

  Object initializerElement() {
    return new @NewArrayA Object[][] {{}};
  }

  Object initializerFirst() {
    return new Object @NewArrayA [][] {{}};
  }

  Object initializerSecond() {
    return new Object[] @NewArrayA [] {{}};
  }

  Object noASTPath() {
    return new @NewArrayA Object[1];
  }
}

@Target({ElementType.METHOD, ElementType.TYPE_USE})
@interface NewArrayA {}
