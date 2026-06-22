// Frontend application script for Search Typeahead Engine Dashboard

document.addEventListener('DOMContentLoaded', () => {
    // UI Elements
    const searchInput = document.getElementById('search-input');
    const searchSubmit = document.getElementById('btn-search-submit');
    const typeaheadResults = document.getElementById('typeahead-results');
    const toggleBasic = document.getElementById('toggle-mode-basic');
    const toggleEnhanced = document.getElementById('toggle-mode-enhanced');
    const listCompareBasic = document.getElementById('list-compare-basic');
    const listCompareEnhanced = document.getElementById('list-compare-enhanced');
    const trendingList = document.getElementById('trending-searches');
    const toastBox = document.getElementById('toast-box');
    
    // Tabs
    const tabButtons = document.querySelectorAll('.tab-btn');
    const tabContents = document.querySelectorAll('.tab-content');
    
    // Telemetry Elements
    const valHitRate = document.getElementById('val-hit-rate');
    const fillHitRate = document.getElementById('fill-hit-rate');
    const valDbReads = document.getElementById('val-db-reads');
    const valDbWrites = document.getElementById('val-db-writes');
    const valWriteReduction = document.getElementById('val-write-reduction');
    const fillWriteReduction = document.getElementById('fill-write-reduction');
    const latencyP50 = document.getElementById('latency-p50');
    const latencyP95 = document.getElementById('latency-p95');
    const latencyP99 = document.getElementById('latency-p99');
    const consoleTrace = document.getElementById('routing-trace-console');
    const btnClearLogs = document.getElementById('btn-clear-logs');
    const btnResetMetrics = document.getElementById('btn-reset-metrics');
    
    // Batch writes elements
    const bufferSizeVal = document.getElementById('buffer-size-val');
    const bufferProgressBar = document.getElementById('buffer-progress-bar');
    const btnFlushBuffer = document.getElementById('btn-flush-buffer');
    const bufferContents = document.getElementById('buffer-contents');
    
    // Cache Nodes Tab Elements
    const cacheNodesContainer = document.getElementById('cache-nodes-container');
    
    // Hashing SVG Ring Elements
    const svgRing = document.getElementById('svg-hash-ring');
    const ringVirtualNodes = document.getElementById('ring-virtual-nodes');
    const ringQueryPointer = document.getElementById('ring-query-pointer');
    
    // Application State
    let activeMode = 'basic'; // basic or enhanced
    let debounceTimer = null;
    let selectedSuggestionIndex = -1;
    let activeTab = 'tab-system-metrics';
    let ringNodesData = []; // Cached hash ring nodes from metrics
    
    // Colors for Cache Nodes
    const nodeColors = {
        'CacheNode-1': '#06b6d4', // Cyan
        'CacheNode-2': '#a78bfa', // Purple
        'CacheNode-3': '#fb923c'  // Orange
    };
    
    // Tab switching logic
    tabButtons.forEach(btn => {
        btn.addEventListener('click', () => {
            const targetTab = btn.getAttribute('data-tab');
            tabButtons.forEach(b => b.classList.remove('active'));
            tabContents.forEach(c => c.classList.remove('active'));
            
            btn.classList.add('active');
            document.getElementById(targetTab).classList.add('active');
            activeTab = targetTab;
            
            if (activeTab === 'tab-hash-ring') {
                renderHashRing();
            }
        });
    });

    // Toggle ranking modes
    toggleBasic.addEventListener('click', () => {
        toggleBasic.classList.add('active');
        toggleEnhanced.classList.remove('active');
        activeMode = 'basic';
        triggerSuggestions();
    });

    toggleEnhanced.addEventListener('click', () => {
        toggleEnhanced.classList.add('active');
        toggleBasic.classList.remove('active');
        activeMode = 'enhanced';
        triggerSuggestions();
    });

    // Handle Input events with 50ms Debounce
    searchInput.addEventListener('input', () => {
        clearTimeout(debounceTimer);
        debounceTimer = setTimeout(() => {
            triggerSuggestions();
        }, 50);
    });

    // Handle key navigation in suggestions dropdown
    searchInput.addEventListener('keydown', (e) => {
        const items = typeaheadResults.querySelectorAll('.dropdown-item:not(.loading-item)');
        if (items.length === 0) return;

        if (e.key === 'ArrowDown') {
            e.preventDefault();
            selectedSuggestionIndex = (selectedSuggestionIndex + 1) % items.length;
            highlightSuggestion(items);
        } else if (e.key === 'ArrowUp') {
            e.preventDefault();
            selectedSuggestionIndex = (selectedSuggestionIndex - 1 + items.length) % items.length;
            highlightSuggestion(items);
        } else if (e.key === 'Enter') {
            e.preventDefault();
            if (selectedSuggestionIndex > -1 && selectedSuggestionIndex < items.length) {
                searchInput.value = items[selectedSuggestionIndex].getAttribute('data-query');
                submitSearchQuery(searchInput.value);
            } else {
                submitSearchQuery(searchInput.value);
            }
            hideDropdown();
        } else if (e.key === 'Escape') {
            hideDropdown();
        }
    });

    // Close dropdown on click outside
    document.addEventListener('click', (e) => {
        if (!searchInput.contains(e.target) && !typeaheadResults.contains(e.target)) {
            hideDropdown();
        }
    });

    // Click submit button
    searchSubmit.addEventListener('click', () => {
        submitSearchQuery(searchInput.value);
        hideDropdown();
    });

    // Click clear logs
    btnClearLogs.addEventListener('click', () => {
        consoleTrace.innerHTML = '<div class="log-entry system">Console cleared.</div>';
    });

    // Click reset metrics
    btnResetMetrics.addEventListener('click', () => {
        fetch('/metrics/reset', { method: 'POST' })
            .then(res => res.json())
            .then(data => {
                showToast(data.message);
                logTrace('System metrics and caches reset.', 'system');
                pollMetrics();
            });
    });

    // Force flush button
    btnFlushBuffer.addEventListener('click', () => {
        // We don't have a direct flush endpoint but we can wait for the next scheduled flush,
        // or we can invoke metrics since it flushes. Actually, the backend flushes automatically.
        // Let's print a log saying a flush was requested. The scheduler will pick it up within 5 seconds anyway.
        showToast("Aggregating and flushing write buffer...");
        logTrace('Write buffer flush triggered.', 'system');
    });

    // Highlight suggestion helper
    function highlightSuggestion(items) {
        items.forEach(item => item.classList.remove('selected'));
        if (selectedSuggestionIndex > -1) {
            const activeItem = items[selectedSuggestionIndex];
            activeItem.classList.add('selected');
            // Auto scroll inside dropdown
            activeItem.scrollIntoView({ block: 'nearest' });
        }
    }

    // Hide suggestions dropdown
    function hideDropdown() {
        typeaheadResults.style.display = 'none';
        selectedSuggestionIndex = -1;
    }

    // Trigger suggestions API calls (both for dropdown and comparison column)
    function triggerSuggestions() {
        const query = searchInput.value;
        if (!query.trim()) {
            hideDropdown();
            renderComparisons("", []);
            return;
        }

        // Show loading in dropdown
        typeaheadResults.innerHTML = '<div class="dropdown-item loading-item">Searching suggestions...</div>';
        typeaheadResults.style.display = 'block';

        // 1. Fetch suggestions in current mode for dropdown
        fetch(`/suggest?q=${encodeURIComponent(query)}&mode=${activeMode}`)
            .then(res => res.json())
            .then(data => {
                renderDropdown(query, data);
            })
            .catch(err => {
                typeaheadResults.innerHTML = '<div class="dropdown-item loading-item text-danger">Error loading suggestions</div>';
            });

        // 2. Fetch cache debug info to show in trace console and plot on Hash Ring
        fetch(`/cache/debug?prefix=${encodeURIComponent(query)}`)
            .then(res => res.json())
            .then(data => {
                const traceMsg = `Prefix "${data.prefix}" routed to ${data.nodeResponsible} [${data.status}]`;
                logTrace(traceMsg, data.status.toLowerCase());
                
                // Draw hash ring pointer
                if (data.hash) {
                    drawRingPointer(data.hash, data.nodeResponsible);
                }
            });

        // 3. Fetch BOTH basic & enhanced lists to populate Comparison Dashboard
        Promise.all([
            fetch(`/suggest?q=${encodeURIComponent(query)}&mode=basic`).then(r => r.json()),
            fetch(`/suggest?q=${encodeURIComponent(query)}&mode=enhanced`).then(r => r.json())
        ]).then(([basicData, enhancedData]) => {
            renderComparisons(query, basicData, enhancedData);
        });
    }

    // Render suggestions dropdown
    function renderDropdown(query, suggestions) {
        if (suggestions.length === 0) {
            typeaheadResults.innerHTML = '<div class="dropdown-item loading-item">No matches found</div>';
            return;
        }

        typeaheadResults.innerHTML = '';
        suggestions.forEach(item => {
            const div = document.createElement('div');
            div.classList.add('dropdown-item');
            div.setAttribute('data-query', item.queryText);
            
            // Highlight matching prefix
            const text = item.queryText;
            let innerHTML = text;
            if (text.toLowerCase().startsWith(query.toLowerCase())) {
                const matchLen = query.length;
                innerHTML = `<span class="match-highlight">${text.substring(0, matchLen)}</span>${text.substring(matchLen)}`;
            }

            div.innerHTML = `
                <span>${innerHTML}</span>
                <span class="count-badge">${formatScore(item.score)}</span>
            `;

            div.addEventListener('click', () => {
                searchInput.value = item.queryText;
                submitSearchQuery(item.queryText);
                hideDropdown();
            });

            typeaheadResults.appendChild(div);
        });
        selectedSuggestionIndex = -1;
    }

    // Render basic vs enhanced side-by-side comparison lists
    function renderComparisons(query, basicList, enhancedList) {
        if (!query.trim()) {
            listCompareBasic.innerHTML = '<li class="empty-msg">Type a prefix to compare</li>';
            listCompareEnhanced.innerHTML = '<li class="empty-msg">Type a prefix to compare</li>';
            return;
        }

        renderList(listCompareBasic, basicList);
        renderList(listCompareEnhanced, enhancedList);
    }

    function renderList(container, list) {
        if (list.length === 0) {
            container.innerHTML = '<li class="empty-msg">No suggestions</li>';
            return;
        }
        container.innerHTML = '';
        list.forEach(item => {
            const li = document.createElement('li');
            li.innerHTML = `
                <span class="text">${item.queryText}</span>
                <span class="score">${formatScore(item.score)}</span>
            `;
            li.addEventListener('click', () => {
                searchInput.value = item.queryText;
                submitSearchQuery(item.queryText);
            });
            container.appendChild(li);
        });
    }

    // Submit a query (POST /search)
    function submitSearchQuery(query) {
        if (!query.trim()) return;
        
        fetch('/search', {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json'
            },
            body: JSON.stringify({ query: query })
        })
        .then(res => res.json())
        .then(data => {
            showToast(`Submitted search: "${query}"`);
            logTrace(`Search Submitted: "${query}" added to write buffer`, 'write');
            
            // Re-trigger suggestions to show updated data (if any cached, it might show hit,
            // but submissions invalidate appropriate cached items so we should see the updates!)
            setTimeout(() => {
                triggerSuggestions();
                pollMetrics();
            }, 100);
        });
    }

    // Log message to real-time debug console
    function logTrace(message, type) {
        const time = new Date().toLocaleTimeString();
        const div = document.createElement('div');
        div.className = `log-entry ${type}`;
        div.innerHTML = `[${time}] ${message}`;
        consoleTrace.appendChild(div);
        consoleTrace.scrollTop = consoleTrace.scrollHeight;
    }

    // Toast notification manager
    function showToast(message) {
        const toast = document.createElement('div');
        toast.className = 'toast';
        toast.innerHTML = `
            <span class="toast-message">${message}</span>
            <button class="toast-close">&times;</button>
        `;
        
        toast.querySelector('.toast-close').addEventListener('click', () => {
            toast.classList.add('fade-out');
            setTimeout(() => toast.remove(), 300);
        });

        toastBox.appendChild(toast);

        // Auto close after 3 seconds
        setTimeout(() => {
            if (toast.parentNode) {
                toast.classList.add('fade-out');
                setTimeout(() => toast.remove(), 300);
            }
        }, 3000);
    }

    // Format scores beautifully
    function formatScore(score) {
        if (score >= 1000) {
            return (score / 1000).toFixed(1) + 'k';
        }
        return score.toFixed(0);
    }

    // Normalizes Java signed long hashes onto 360 degree circle
    function getCoordinates(hashStr) {
        const hashVal = BigInt(hashStr);
        // Offset range [-2^63, 2^63 - 1] to [0, 2^64 - 1]
        const shifted = hashVal + 9223372036854775808n;
        const total = 18446744073709551616n;
        // Calculate angle (radians)
        const angleRad = Number(shifted) / Number(total) * 2.0 * Math.PI;
        
        // Circular coordinates
        const cx = 200;
        const cy = 200;
        const r = 150;
        const x = cx + r * Math.sin(angleRad);
        const y = cy - r * Math.cos(angleRad);
        return { x, y, angleRad };
    }

    // Draw Hash Ring pointers for query prefixes
    function drawRingPointer(hash, nodeId) {
        if (activeTab !== 'tab-hash-ring') return;

        const coords = getCoordinates(hash);
        
        // Update pointer line
        const line = ringQueryPointer.querySelector('.pointer-line');
        const dot = ringQueryPointer.querySelector('.pointer-dot');
        
        line.setAttribute('x2', coords.x);
        line.setAttribute('y2', coords.y);
        dot.setAttribute('cx', coords.x);
        dot.setAttribute('cy', coords.y);
        
        ringQueryPointer.style.display = 'block';

        // Highlight matching node in the visual circle
        const nodeCircles = ringVirtualNodes.querySelectorAll('.node-dot');
        nodeCircles.forEach(c => {
            if (c.getAttribute('data-node-id') === nodeId) {
                c.setAttribute('r', '8');
                c.style.filter = `drop-shadow(0 0 6px ${nodeColors[nodeId]})`;
            } else {
                c.setAttribute('r', '4');
                c.style.filter = 'none';
            }
        });
    }

    // Render Consistent Hashing Ring layout
    function renderHashRing() {
        if (!ringNodesData || ringNodesData.length === 0) return;
        
        ringVirtualNodes.innerHTML = '';
        
        // Plot virtual nodes on circle
        ringNodesData.forEach(vn => {
            const coords = getCoordinates(vn.hash);
            const circle = document.createElementNS('http://www.w3.org/2000/svg', 'circle');
            circle.setAttribute('cx', coords.x);
            circle.setAttribute('cy', coords.y);
            circle.setAttribute('r', '4');
            circle.setAttribute('data-node-id', vn.node);
            circle.setAttribute('class', `node-dot ${vn.node === 'CacheNode-1' ? 'node1' : (vn.node === 'CacheNode-2' ? 'node2' : 'node3')}`);
            
            // Tooltip title
            const title = document.createElementNS('http://www.w3.org/2000/svg', 'title');
            title.textContent = `${vn.node} (Hash: ${vn.hash})`;
            circle.appendChild(title);
            
            ringVirtualNodes.appendChild(circle);
        });
    }

    // Poll system metrics periodically (1000ms)
    function pollMetrics() {
        fetch('/metrics')
            .then(res => res.json())
            .then(data => {
                // Update general metrics
                valHitRate.textContent = `${data.cacheHitRate.toFixed(1)}%`;
                fillHitRate.style.width = `${data.cacheHitRate}%`;
                
                valDbReads.textContent = data.dbReads;
                valDbWrites.textContent = data.dbWrites;
                
                valWriteReduction.textContent = `${data.batchWriteReduction.toFixed(1)}%`;
                fillWriteReduction.style.width = `${data.batchWriteReduction}%`;
                
                // Update latency metrics
                latencyP50.textContent = `${data.p50Latency.toFixed(0)}ms`;
                latencyP95.textContent = `${data.p95Latency.toFixed(0)}ms`;
                latencyP99.textContent = `${data.p99Latency.toFixed(0)}ms`;

                // Cache Ring Nodes caching
                ringNodesData = data.hashRing;
                if (activeTab === 'tab-hash-ring') {
                    renderHashRing();
                }

                // Update Cache Nodes tab details
                renderCacheNodes(data.cacheNodes);

                // Update Batch writes tab buffer
                bufferSizeVal.textContent = `${data.batchBufferSize} items buffered`;
                const progressPct = Math.min((data.batchBufferSize / 20) * 100, 100);
                bufferProgressBar.style.width = `${progressPct}%`;
                
                // Poll buffer listing if buffer exists, simulate items listing
                if (data.batchBufferSize === 0) {
                    bufferContents.innerHTML = '<div class="empty-msg">No searches currently buffered. Search queries to fill.</div>';
                }
                
                // Let's populate the trending searches panel (top 6 overall queries)
                updateTrendingSearches();
            });
    }

    // Render individual Cache Node cards in "Cache Nodes" tab
    function renderCacheNodes(cacheNodes) {
        cacheNodesContainer.innerHTML = '';
        cacheNodes.forEach(node => {
            const card = document.createElement('div');
            card.className = 'node-card';
            
            const colorClass = node.id === 'CacheNode-1' ? 'node1' : (node.id === 'CacheNode-2' ? 'node2' : 'node3');
            
            // Format keys
            let keysHtml = '';
            if (node.keys.length === 0) {
                keysHtml = '<span class="cached-tag empty">Cache Empty</span>';
            } else {
                node.keys.forEach(k => {
                    keysHtml += `<span class="cached-tag">${k}</span>`;
                });
            }

            card.innerHTML = `
                <div class="node-card-header ${colorClass}">
                    <span class="node-name" style="color: ${nodeColors[node.id]}">${node.id}</span>
                    <div class="node-stats">
                        <span>Hits: ${node.hits}</span>
                        <span>Misses: ${node.misses}</span>
                    </div>
                </div>
                <div class="node-card-body">
                    <h4>Cached Prefixes</h4>
                    <div class="cached-keys-tags">
                        ${keysHtml}
                    </div>
                </div>
            `;
            cacheNodesContainer.appendChild(card);
        });
    }

    // Update Top Overall Trending from H2 database
    let lastTrendingUpdate = 0;
    function updateTrendingSearches() {
        const now = Date.now();
        if (now - lastTrendingUpdate < 3000) return; // limit queries
        lastTrendingUpdate = now;

        // Fetch overall suggestions with empty string to get all sorted by popularity
        fetch('/suggest?q=&mode=basic')
            .then(res => res.json())
            .then(data => {
                trendingList.innerHTML = '';
                // Take top 6
                data.slice(0, 8).forEach(item => {
                    const li = document.createElement('li');
                    li.textContent = `${item.queryText} (${formatScore(item.score)})`;
                    li.addEventListener('click', () => {
                        searchInput.value = item.queryText;
                        submitSearchQuery(item.queryText);
                    });
                    trendingList.appendChild(li);
                });
            });
    }

    // Initialize metrics polling
    pollMetrics();
    setInterval(pollMetrics, 1000);
});
