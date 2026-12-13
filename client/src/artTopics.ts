// The art half of the reference, one page per topic at /help/art/<id>. Each
// entry names the sections of art.ts it shows; the index at /help lists them
// by group. A section title not listed here is a bug: art.ts throws on it, so
// a new gallery cannot ship without a page.

export interface ArtTopic { id: string; title: string; group: string; sections: string[]; }

export const ART_TOPICS: ArtTopic[] = [
  { id: 'furniture', title: 'Furniture and items', group: 'World art', sections: ['Furniture & items'] },
  { id: 'drone', title: "The steward's drone", group: 'World art', sections: ["The steward's drone"] },
  { id: 'loader', title: 'The facility loader', group: 'World art', sections: ['The facility loader'] },
  { id: 'concealment', title: 'Concealment', group: 'World art', sections: ['Concealment'] },
  { id: 'vegetation', title: 'Vegetation', group: 'World art', sections: ['Vegetation sprites'] },
  { id: 'flora', title: 'Large flora', group: 'World art', sections: ['Large flora'] },
  { id: 'water', title: 'Water', group: 'World art', sections: ['Water glints', 'Moving water'] },
  { id: 'deep', title: 'Steam, magma and crystals', group: 'World art', sections: ['Steam', 'Magma, crystals and still water'] },
  { id: 'creatures', title: 'Creatures', group: 'Creature art', sections: ['Creatures'] },
  { id: 'bodies', title: 'Body shapes', group: 'Creature art',
    sections: ['Body plans', 'Herbivore bodies', 'Predator bodies', 'Scavenger bodies', 'Parasite bodies'] },
  { id: 'body-scan', title: 'Body scan', group: 'Creature art', sections: ['Body scan'] },
  { id: 'badges', title: 'Badges', group: 'Creature art', sections: ['Expressions — what each badge says'] },
  { id: 'overlay', title: 'Viewer overlays', group: 'Creature art', sections: ['Viewer overlay language'] },
  { id: 'bakes', title: 'Atlas and server bakes', group: 'Bakes', sections: ['Atlas bakes', 'Server-baked art'] },
];

/** The art topic a section of art.ts belongs to. */
export function artTopicOf(section: string): ArtTopic {
  const t = ART_TOPICS.find(a => a.sections.includes(section));
  if (!t) throw new Error(`art section "${section}" has no topic in artTopics.ts`);
  return t;
}
