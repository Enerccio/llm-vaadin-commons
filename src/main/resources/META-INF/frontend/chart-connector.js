import {Chart, registerables} from 'chart.js';

Chart.register(...registerables);

/** The text and grid colors of the Lumo theme as the element shows it (empty when the theme sets none). */
function themeColors(element) {
    const style = getComputedStyle(element);
    return {
        text: style.getPropertyValue('--lumo-body-text-color').trim(),
        grid: style.getPropertyValue('--lumo-contrast-10pct').trim()
    };
}

/** Makes the colors the defaults of the charts drawn from now on. */
function setDefaults(colors) {
    if (colors.text) {
        Chart.defaults.color = colors.text;
    }
    if (colors.grid) {
        Chart.defaults.borderColor = colors.grid;
    }
}

/**
 * Gives a chart already drawn the colors, in the configuration it was drawn from: its options resolved the defaults
 * of then, so new defaults alone do not reach it.
 */
function recolor(chart, colors) {
    const options = chart.config.options;
    const part = (owner, name) => owner[name] || (owner[name] = {});
    if (colors.text) {
        options.color = colors.text;
        part(part(part(options, 'plugins'), 'legend'), 'labels').color = colors.text;
    }
    Object.values(options.scales || {}).forEach(scale => {
        if (colors.text) {
            part(scale, 'ticks').color = colors.text;
            part(scale, 'title').color = colors.text;
        }
        if (colors.grid) {
            part(scale, 'grid').color = colors.grid;
            part(scale, 'border').color = colors.grid;
        }
    });
    chart.update('none');
}

/** The charts on the page; a chart whose element has left the page is destroyed, it is not drawn again. */
function chartsOnPage() {
    Object.values(Chart.instances)
        .filter(chart => !chart.canvas || !chart.canvas.isConnected)
        .forEach(chart => chart.destroy());
    return Object.values(Chart.instances);
}

// Switching between the light and the dark theme (the theme attribute and the color-scheme style of the page) redraws
// the charts on the page in the colors of the new theme, each in the colors its own element shows.
new MutationObserver(() => {
    const charts = chartsOnPage();
    if (charts.length === 0) {
        return;
    }
    setDefaults(themeColors(document.documentElement));
    charts.forEach(chart => recolor(chart, themeColors(chart.canvas.parentElement || document.documentElement)));
}).observe(document.documentElement, {attributes: true, attributeFilter: ['theme', 'style']});

/**
 * Draws the Chart.js chart described by the configuration into the element, replacing the chart drawn there before.
 * Text colors follow the Lumo theme of the page.
 */
export function renderChart(element, chartConfig) {
    chartsOnPage();
    setDefaults(themeColors(element));

    let canvas = element.querySelector('canvas');
    if (canvas) {
        const previous = Chart.getChart(canvas);
        if (previous) {
            previous.destroy();
        }
    } else {
        canvas = document.createElement('canvas');
        element.appendChild(canvas);
    }

    chartConfig.options = chartConfig.options || {};
    chartConfig.options.responsive = true;
    chartConfig.options.maintainAspectRatio = false;

    new Chart(canvas, chartConfig);
}

window.renderChart = renderChart;
