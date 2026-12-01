/**
 * The client route use record ({@code telemetry.client_route_use}): which client signature each user calls each route
 * family with, kept so engineering can see from SQL which installed client contracts are still called before one is
 * retired.
 *
 * <p>New code: it holds user ids and route patterns, never a login or a uid, and depends on no old structure.
 * {@code LastSeenFilter}, the edge adapter that reads the request, shapes the values it records.</p>
 */
package org.nmcpye.datarun.clientrouteuse;
