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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.opengroup.osdu.core.common.feature.IFeatureFlag;
import org.opengroup.osdu.core.common.model.http.AppException;
import org.opengroup.osdu.core.common.model.http.DpsHeaders;
import org.opengroup.osdu.storage.util.StorageFilter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AzureCollaborationFilterTest {

    private static final String HEADER = "x-collaboration";
    private static final String COLLABORATION = "id=9e1c4e74-3b9b-4b17-a0d5-67766558ec65,application=pws";

    @Mock
    private IFeatureFlag featureFlag;
    @Mock
    private HttpServletRequest request;
    @Mock
    private HttpServletResponse response;
    @Mock
    private FilterChain chain;

    private AzureCollaborationFilter filter;

    @BeforeEach
    void setUp() {
        filter = new AzureCollaborationFilter(featureFlag, List.of("info", "health", "swagger", "api-docs"));
        lenient().when(request.getContextPath()).thenReturn("/api/storage/v2");
        lenient().when(request.getRequestURI()).thenReturn("/api/storage/v2/records");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUT", "GET", "DELETE"})
    void rejectsHeaderWith423WhenFlagIsOff(String method) throws Exception {
        lenient().when(request.getMethod()).thenReturn(method);
        when(request.getHeader(HEADER)).thenReturn(COLLABORATION);
        when(featureFlag.isFeatureEnabled("collaborations-enabled")).thenReturn(false);

        AppException e = assertThrows(AppException.class, () -> filter.doFilter(request, response, chain));

        assertEquals(423, e.getError().getCode());
        assertEquals("Locked", e.getError().getReason());
        assertEquals("Feature is not enabled on this environment", e.getError().getMessage());
        verify(chain, never()).doFilter(request, response);
    }

    @Test
    void passesHeaderThroughWhenFlagIsOn() throws Exception {
        when(request.getHeader(HEADER)).thenReturn(COLLABORATION);
        when(featureFlag.isFeatureEnabled("collaborations-enabled")).thenReturn(true);

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
    }

    @Test
    void passesRequestWithoutHeaderWithoutReadingFlag() throws Exception {
        when(request.getHeader(HEADER)).thenReturn(null);

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verifyNoInteractions(featureFlag);
    }

    @Test
    void passesEmptyHeaderWithoutReadingFlag() throws Exception {
        when(request.getHeader(HEADER)).thenReturn("");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verifyNoInteractions(featureFlag);
    }

    @Test
    void passesExcludedPathWithHeaderWithoutReadingFlag() throws Exception {
        when(request.getHeader(HEADER)).thenReturn(COLLABORATION);
        when(request.getRequestURI()).thenReturn("/api/storage/v2/info");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verifyNoInteractions(featureFlag);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/api/storage/v2/records/opendes:well:info",
        "/api/storage/v2/records/opendes:well:info:delete",
        "/api/storage/v2/records/opendes:health:1/versions",
        "/api/storage/v2/records/versions/opendes:api-docs:1",
    })
    void rejectsRecordPathsThatContainAnExcludedWord(String uri) {
        when(request.getHeader(HEADER)).thenReturn(COLLABORATION);
        when(request.getRequestURI()).thenReturn(uri);
        when(featureFlag.isFeatureEnabled("collaborations-enabled")).thenReturn(false);

        AppException e = assertThrows(AppException.class, () -> filter.doFilter(request, response, chain));

        assertEquals(423, e.getError().getCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/storage/v2/info", "/api/storage/v2/info/", "/api/storage/v2/api-docs/swagger-config"})
    void passesExcludedEndpointsWithoutReadingFlag(String uri) throws Exception {
        when(request.getHeader(HEADER)).thenReturn(COLLABORATION);
        when(request.getRequestURI()).thenReturn(uri);

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verifyNoInteractions(featureFlag);
    }

    @Test
    void storageFilterWritesOriginal423Body() throws Exception {
        DpsHeaders dpsHeaders = mock(DpsHeaders.class);
        when(dpsHeaders.getAuthorization()).thenReturn("Bearer token");
        when(dpsHeaders.getPartitionId()).thenReturn("opendes");
        when(featureFlag.isFeatureEnabled("collaborations-enabled")).thenReturn(false);

        StorageFilter storageFilter = new StorageFilter();
        ReflectionTestUtils.setField(storageFilter, "dpsHeaders", dpsHeaders);
        ReflectionTestUtils.setField(storageFilter, "excludedPaths", List.of("info"));
        ReflectionTestUtils.setField(storageFilter, "ACCESS_CONTROL_ALLOW_ORIGIN_DOMAINS", "*");

        MockHttpServletRequest put = new MockHttpServletRequest("PUT", "/api/storage/v2/records");
        put.setContextPath("/api/storage/v2");
        put.addHeader(HEADER, COLLABORATION);
        MockHttpServletResponse out = new MockHttpServletResponse();

        storageFilter.doFilter(put, out, (req, res) -> filter.doFilter(req, res, chain));

        assertEquals(423, out.getStatus());
        assertEquals("{\"code\": 423,\"reason\": \"Locked\",\"message\": \"Feature is not enabled on this environment\"}",
                out.getContentAsString());
        verifyNoInteractions(chain);
    }

    @Test
    void propagatesPartitionLookupFailureForHeaderRequests() {
        AppException partitionError = new AppException(500, "Partition", "lookup failed");
        when(request.getHeader(HEADER)).thenReturn(COLLABORATION);
        when(featureFlag.isFeatureEnabled("collaborations-enabled")).thenThrow(partitionError);

        AppException e = assertThrows(AppException.class, () -> filter.doFilter(request, response, chain));

        assertEquals(partitionError, e);
    }
}
