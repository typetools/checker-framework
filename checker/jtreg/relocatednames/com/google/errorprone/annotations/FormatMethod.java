// Upstream version (this is a clean-room reimplementation of its interface):
// https://github.com/google/error-prone/blob/master/annotations/src/main/java/com/google/errorprone/annotations/FormatMethod.java

package com.google.errorprone.annotations;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Retention(RetentionPolicy.CLASS)
@Target({ElementType.METHOD, ElementType.CONSTRUCTOR})
public @interface FormatMethod {}
