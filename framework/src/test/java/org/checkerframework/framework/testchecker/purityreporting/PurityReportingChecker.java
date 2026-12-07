package org.checkerframework.framework.testchecker.purityreporting;

import org.checkerframework.common.basetype.BaseTypeChecker;

/**
 * A checker whose visitor overrides only the two-argument {@code
 * BaseTypeVisitor.reportPurityErrors}, to test that the override receives the purity errors of both
 * method bodies and lambda bodies.
 */
public class PurityReportingChecker extends BaseTypeChecker {}
