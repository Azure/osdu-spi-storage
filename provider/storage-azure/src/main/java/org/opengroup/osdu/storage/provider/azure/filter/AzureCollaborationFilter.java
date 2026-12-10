// Copyright © Microsoft Corporation
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package org.opengroup.osdu.storage.provider.azure.filter;

import com.google.common.base.Strings;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import org.apache.http.HttpStatus;
import org.opengroup.osdu.core.common.feature.IFeatureFlag;
import org.opengroup.osdu.core.common.model.http.AppException;
import org.opengroup.osdu.storage.util.CollaborationContextHelper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Rejects x-collaboration requests with 423 unless the partition sets collaborations-enabled.
 * Azure SPI has no consumer for the collaboration topic, so those records would never be indexed.
 */
@Order(9)
@Component
public class AzureCollaborationFilter implements Filter {

    static final String COLLABORATIONS_FEATURE_NAME = "collaborations-enabled";

    private final IFeatureFlag featureFlag;
    private final List<String> excludedPaths;

    public AzureCollaborationFilter(
            IFeatureFlag featureFlag,
            @Value("#{'${collaborationFilter.excludedPaths:info,swagger,health,liveness_check,api-docs}'.split(',')}")
            List<String> excludedPaths) {
        this.featureFlag = featureFlag;
        this.excludedPaths = excludedPaths;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest httpRequest = (HttpServletRequest) request;
        if (!Strings.isNullOrEmpty(httpRequest.getHeader(CollaborationContextHelper.X_COLLABORATION_HEADER_NAME))
                && !isExcludedEndpoint(httpRequest)
                && !featureFlag.isFeatureEnabled(COLLABORATIONS_FEATURE_NAME)) {
            // StorageFilter (@Order(8)) turns this into the JSON error response.
            throw new AppException(HttpStatus.SC_LOCKED, "Locked", "Feature is not enabled on this environment");
        }
        chain.doFilter(request, response);
    }

    // Whole path or path prefix only: a record id such as opendes:well:info must not match "info".
    private boolean isExcludedEndpoint(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length()).replaceAll("^/+|/+$", "");
        return excludedPaths.stream().anyMatch(excluded -> path.equals(excluded) || path.startsWith(excluded + "/"));
    }
}
