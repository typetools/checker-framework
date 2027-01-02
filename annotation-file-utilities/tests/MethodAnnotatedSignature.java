package org.checkerframework.afu.annotator.tests;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import java.util.List;
import java.util.Map;

// This test ensures that the annotator finds a method whose signature contains type annotations.
public class MethodAnnotatedSignature {

  <T extends @SignatureA Comparable<T>> void genericBound(T t) {}

  <T extends java.lang.@SignatureA Number> void qualifiedBound(T t) {}

  void qualifiedParameter(java.lang.@SignatureA Number n) {}

  void arrayParameter(Number @SignatureA [] a) {}

  void secondArrayDimension(Number[] @SignatureA [] a) {}

  void varargs(Number @SignatureA ... a) {}

  void typeArgument(List<@SignatureA String> l) {}

  void annotationArgument(java.util.@SignatureB("<") List<String> l) {}

  void memberType(Map.@SignatureA Entry<String, String> e) {}

  java.lang.@SignatureA Number qualifiedReturn() {
    return null;
  }

  class ClassBound<T extends @SignatureA Comparable<T>> {
    void classBound(T t) {}
  }
}

@interface SignatureDecl {}

@Target(ElementType.TYPE_USE)
@interface SignatureA {}

@Target(ElementType.TYPE_USE)
@interface SignatureB {
  String value();
}
