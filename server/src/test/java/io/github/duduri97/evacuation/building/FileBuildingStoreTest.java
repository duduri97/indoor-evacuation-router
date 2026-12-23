package io.github.duduri97.evacuation.building;

class FileBuildingStoreTest extends BuildingStoreContract {

	private final BuildingStore store = new FileBuildingStore();

	@Override
	protected BuildingStore store() {
		return store;
	}
}
