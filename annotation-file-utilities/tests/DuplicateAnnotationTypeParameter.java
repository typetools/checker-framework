package org.checkerframework.afu.annotator.tests;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

// This test ensures that an annotation is not inserted on a type parameter that already has the
// annotation, but is inserted if only the enclosing class or method, or only the type parameter's
// bound, has the annotation.
public class DuplicateAnnotationTypeParameter {

  class Present<@TypeParameterA T> {}

  @TypeParameterA
  class PresentAndEnclosing<@TypeParameterA T> {}

  @TypeParameterA
  class Enclosing<T> {}

  class PresentOnBound<T extends @TypeParameterA Number> {}

  class ImplicitBound<@TypeParameterA T> {}

  class InterfaceBound<@TypeParameterA T extends Comparable<T>> {}

  <@TypeParameterA T, U> void present(T t, U u) {}

  @TypeParameterA
  <@TypeParameterA T> void presentAndEnclosing(T t) {}

  <@TypeParameterA T, U> void presentASTPath(T t, U u) {}

  <@TypeParameterA T> void implicitBoundASTPath(T t) {}
}

@Target({ElementType.TYPE, ElementType.METHOD, ElementType.TYPE_USE})
@interface TypeParameterA {}
