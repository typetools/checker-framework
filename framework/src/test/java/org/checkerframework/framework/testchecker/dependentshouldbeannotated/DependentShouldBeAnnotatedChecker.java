package org.checkerframework.framework.testchecker.dependentshouldbeannotated;

import org.checkerframework.common.basetype.BaseTypeChecker;

/**
 * A checker whose applier overrides {@code
 * QualifierDefaults.DefaultApplierElement.shouldBeAnnotated}, so that whether a default applies to
 * a type depends on the defaults that have already been applied to the type.
 */
public class DependentShouldBeAnnotatedChecker extends BaseTypeChecker {}
