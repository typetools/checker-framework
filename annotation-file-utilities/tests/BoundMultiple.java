package org.checkerframework.afu.annotator.tests;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

// This test ensures that when multiple annotations are inserted on an implicit `Object` bound that
// precedes an interface bound, `Object &` is inserted only once, and each annotation is inserted on
// the correct bound.
public class BoundMultiple {

  class Two<T extends Comparable<T>> {}

  class SameOnInterface<T extends Comparable<T>> {}

  class EarlierOnInterface<T extends Comparable<T>> {}

  <T extends Comparable<T>> void method(T t) {}
}

@Target(ElementType.TYPE_USE)
@interface BoundA {}

@Target(ElementType.TYPE_USE)
@interface BoundB {}
