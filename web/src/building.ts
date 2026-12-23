import data from '../../data/sample-building.json';

export interface Floor { id: string; name: string; elevation: number; height: number }
export interface Space { id: string; floor: string; name: string; kind: string; polygon: number[][] }
export interface BuildingNode { id: string; floor: string; spaceId: string; x: number; y: number; kind: string }
export interface Link { from: string; to: string; lengthMm: number; kind: string }
export interface Exit { id: string; nodeId: string; name: string }
/** `facing`: compass direction in degrees that a person reading the sign looks in. */
export interface Sign { id: string; nodeId: string; facing: number }

export interface Building {
  name: string;
  notice: string;
  size: { width: number; depth: number };
  floors: Floor[];
  spaces: Space[];
  nodes: BuildingNode[];
  links: Link[];
  exits: Exit[];
  signs: Sign[];
}

export const building: Building = data;
