/**
 * The submission feed (docs/features/submission-feed): DataRun's current-state read model of every submission, for
 * its own reporting and analytics, published in schema {@code feed} by contract version 1, with the publisher's
 * bookkeeping in schema {@code feed_ops}.
 *
 * <p>This package holds what surrounds the publisher: its activation switch, and the reader role reporting reads
 * as, to which the grants on schema {@code feed} converge at every start. Only the publisher
 * ({@code submission.feed.publisher}) writes the two schemas.</p>
 */
package org.nmcpye.datarun.submission.feed;
