CREATE EXTENSION IF NOT EXISTS postgis;

-- One building per database. `seq` keeps the order of the source file: routes break ties by it.
CREATE TABLE building (
    id              smallint PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    name            text NOT NULL,
    notice          text NOT NULL,
    origin_easting  double precision NOT NULL,
    origin_northing double precision NOT NULL,
    width           double precision NOT NULL,
    depth           double precision NOT NULL
);

CREATE TABLE floor (
    id        text PRIMARY KEY,
    seq       integer NOT NULL UNIQUE,
    name      text NOT NULL,
    elevation double precision NOT NULL,
    height    double precision NOT NULL
);

CREATE TABLE space (
    id       text PRIMARY KEY,
    seq      integer NOT NULL UNIQUE,
    floor_id text NOT NULL REFERENCES floor,
    name     text NOT NULL,
    kind     text NOT NULL,
    geom     geometry(Polygon, 5186) NOT NULL CHECK (ST_IsValid(geom))
);
CREATE INDEX space_geom_idx ON space USING gist (geom);

CREATE TABLE node (
    id       text PRIMARY KEY,
    seq      integer NOT NULL UNIQUE,
    space_id text NOT NULL REFERENCES space,
    kind     text NOT NULL,
    geom     geometry(Point, 5186) NOT NULL
);

CREATE TABLE link (
    seq       integer PRIMARY KEY,
    from_id   text NOT NULL REFERENCES node,
    to_id     text NOT NULL REFERENCES node,
    kind      text NOT NULL,
    length_mm integer NOT NULL CHECK (length_mm > 0),
    CHECK (from_id <> to_id)
);

CREATE TABLE building_exit (
    id      text PRIMARY KEY,
    seq     integer NOT NULL UNIQUE,
    node_id text NOT NULL UNIQUE REFERENCES node,
    name    text NOT NULL
);

CREATE TABLE sign (
    id      text PRIMARY KEY,
    seq     integer NOT NULL UNIQUE,
    node_id text NOT NULL REFERENCES node,
    facing  integer NOT NULL CHECK (facing BETWEEN 0 AND 359)
);

-- The single row is what concurrent updates compete for.
CREATE TABLE hazard_state (
    id         smallint PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    revision   bigint NOT NULL,
    updated_at timestamptz NOT NULL
);
INSERT INTO hazard_state (revision, updated_at) VALUES (0, now());

CREATE TABLE hazard_space (
    space_id text PRIMARY KEY REFERENCES space
);
