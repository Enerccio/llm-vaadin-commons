-- resources is an ExtendableEntity (V33 of the first application)
ALTER TABLE resources ADD COLUMN extendedContent blob;
ALTER TABLE resources ADD COLUMN _fulltext clob;
