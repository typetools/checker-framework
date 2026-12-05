// Upstream version (this is a clean-room reimplementation of its interface):
// https://github.com/janino-compiler/janino/blob/master/commons-compiler/src/main/java/org/codehaus/commons/nullanalysis/Nullable.java

package org.codehaus.commons.nullanalysis;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Retention(RetentionPolicy.CLASS)
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.LOCAL_VARIABLE})
public @interface Nullable {}
