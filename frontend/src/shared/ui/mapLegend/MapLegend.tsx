import { useState, type CSSProperties } from 'react';
import { ChevronDown } from 'lucide-react';
import type { LegendItem } from '../../model/situationBoardViewModel';
import styles from './MapLegend.module.css';

export type MapLegendItem = LegendItem & {
  isAvailable?: boolean;
  isSelected?: boolean;
  onToggle?: () => void;
};

type MapLegendProps = {
  className?: string;
  legendItems: MapLegendItem[];
};

const legendSwatchClassNames: Record<string, string> = {
  'legend-swatch area-overall': `${styles.swatch} ${styles.areaOverall}`,
  'legend-swatch area-unit': `${styles.swatch} ${styles.areaUnit}`,
  'legend-swatch area-team': `${styles.swatch} ${styles.areaTeam}`,
  'legend-swatch route-vehicle': `${styles.swatch} ${styles.routeVehicle}`,
  'legend-swatch route-walk': `${styles.swatch} ${styles.routeWalk}`,
  'legend-swatch device-active': `${styles.swatch} ${styles.deviceActive}`,
  'legend-swatch route-compare': `${styles.swatch} ${styles.routeCompare}`,
  'legend-swatch device-normal': `${styles.swatch} ${styles.deviceNormal}`,
  'legend-swatch device-stale': `${styles.swatch} ${styles.deviceStale}`,
  'legend-swatch device-lost': `${styles.swatch} ${styles.deviceLost}`,
  'legend-swatch marker-clue': `${styles.swatch} ${styles.markerClue}`,
  'legend-swatch marker-found': `${styles.swatch} ${styles.markerFound}`,
  'legend-swatch marker-field': `${styles.swatch} ${styles.markerField}`,
  'legend-swatch marker-drone': `${styles.swatch} ${styles.markerDrone}`,
  'legend-swatch marker-dog': `${styles.swatch} ${styles.markerDog}`,
  'legend-swatch marker-support': `${styles.swatch} ${styles.markerSupport}`,
  'legend-swatch marker-note': `${styles.swatch} ${styles.markerNote}`,
};

const communicationStatusLegendClassNames = new Set([
  'legend-swatch device-normal',
  'legend-swatch device-stale',
  'legend-swatch device-lost',
]);

type LegendSwatchStyle = CSSProperties & {
  '--legend-device-route-color'?: string;
};

function getLegendSwatchClassName(item: LegendItem) {
  if (!item.color) return legendSwatchClassNames[item.className] ?? styles.swatch;

  return `${styles.swatch} ${styles.deviceRoute}${item.lineStyle === 'dashed' ? ` ${styles.deviceRouteDashed}` : ''}`;
}

function getLegendSwatchStyle(item: LegendItem): LegendSwatchStyle | undefined {
  return item.color ? { '--legend-device-route-color': item.color } : undefined;
}

function sortLegendItems(legendItems: MapLegendItem[]) {
  const communicationStatusItems = legendItems.filter((item) =>
    communicationStatusLegendClassNames.has(item.className),
  );
  const regularItems = legendItems.filter((item) => !communicationStatusLegendClassNames.has(item.className));
  return [...regularItems, ...communicationStatusItems];
}

export function MapLegend({ className, legendItems }: MapLegendProps) {
  const [isCollapsed, setIsCollapsed] = useState(false);
  const rootClassName = `${styles.legend}${isCollapsed ? ` ${styles.collapsed}` : ''}${className ? ` ${className}` : ''}`;
  const toggleClassName = isCollapsed ? styles.toggle : `${styles.toggle} ${styles.toggleExpanded}`;
  const sortedLegendItems = sortLegendItems(legendItems);

  const handleToggleCollapsed = () => {
    setIsCollapsed((currentState) => !currentState);
  };

  return (
    <section className={rootClassName} aria-label="범례">
      <button
        type="button"
        className={toggleClassName}
        aria-controls="map-legend-list"
        aria-expanded={!isCollapsed}
        aria-label={isCollapsed ? '범례 펼치기' : '범례 접기'}
        onClick={handleToggleCollapsed}
      >
        {isCollapsed ? <span className={styles.toggleLabel}>범례</span> : null}
        <ChevronDown size={16} aria-hidden="true" />
      </button>
      {!isCollapsed ? (
        <div id="map-legend-list" className={styles.list}>
          {sortedLegendItems.map((item) => {
            const { isAvailable = true, isSelected = false, onToggle } = item;
            const rowClassName = [
              styles.row,
              onToggle ? styles.rowButton : styles.rowStatic,
              communicationStatusLegendClassNames.has(item.className) ? styles.rowEmphasis : undefined,
              isSelected ? styles.rowSelected : undefined,
              !isAvailable ? styles.rowDisabled : undefined,
            ]
              .filter(Boolean)
              .join(' ');
            const content = (
              <>
                <span
                  className={getLegendSwatchClassName(item)}
                  style={getLegendSwatchStyle(item)}
                  aria-hidden="true"
                />
                <span>{item.label}</span>
              </>
            );

            return onToggle ? (
              <button
                key={item.label}
                type="button"
                className={rowClassName}
                aria-pressed={isSelected}
                disabled={!isAvailable}
                onClick={onToggle}
              >
                {content}
              </button>
            ) : (
              <div key={item.label} className={rowClassName}>
                {content}
              </div>
            );
          })}
        </div>
      ) : null}
    </section>
  );
}
